@file:OptIn(androidx.media3.common.util.UnstableApi::class, androidx.tv.material3.ExperimentalTvMaterial3Api::class)
package com.nuvio.tv.ui.screens.downloads

import android.net.Uri
import android.view.LayoutInflater
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.FileDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.offline.*
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.Stream
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.Locale
import kotlinx.coroutines.*

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface DownloadsEntryPoint {
    fun profiles(): ProfileManager
}

private val mint = Color(0xff78eed0)
private val panel = Color(0xff14202c)
private val dim = Color(0xffb9c9db)
private fun size(bytes: Long): String = if (bytes >= 1_000_000_000L)
    String.format(Locale.getDefault(), "%.2f GB", bytes / 1e9)
else String.format(Locale.getDefault(), "%.1f MB", bytes / 1e6)

@Composable
internal fun Downloads(profile: Int? = null, title: String = "", stream: Stream? = null, close: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val profiles = remember(app) {
        EntryPointAccessors.fromApplication(app, DownloadsEntryPoint::class.java).profiles()
    }
    val owner = remember { profiles.videoOwner() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val exit by rememberUpdatedState(close)
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) exit() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(owner) {
        profiles.videoOwners.collect { if (it != owner) exit() }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(
        dismissOnClickOutside = false, usePlatformDefaultWidth = false
    )) {
        if (owner == null || (profile != null && owner.profile != profile)) {
            Sheet("Downloads") {
                Text("Aguarde a sincronização do perfil e abra novamente.", color = dim)
                Action("Fechar", close)
            }
        } else {
            val videos = remember(owner) { LocalVideos(app.noBackupFilesDir, owner) }
            if (stream != null) SaveVideo(videos,title,stream,{ profiles.videoOwner() == owner },close)
            else OfflineShelf(videos,close)
        }
    }
}

@Composable
private fun Sheet(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(0.76f).heightIn(max = 460.dp)
        .background(panel, RoundedCornerShape(22.dp)).padding(26.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        content()
    }
}

@Composable
private fun Action(label: String, click: () -> Unit) {
    val focus = remember { FocusRequester() }
    Button(onClick = click, modifier = Modifier.focusRequester(focus)) { Text(label) }
    LaunchedEffect(label) { focus.requestFocus() }
}

@Composable
private fun SaveVideo(store: LocalVideos, title: String, stream: Stream, current: () -> Boolean, close: () -> Unit) {
    var transferring by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(0L to 0L) }
    val direct = remember(stream) { stream.downloadAddress() != null }
    val context = LocalContext.current.applicationContext
    val free by produceState<Long?>(null) { value = withContext(Dispatchers.IO) { context.noBackupFilesDir.usableSpace } }
    val transfer = remember { VideoTransfer() }
    DisposableEffect(transfer) { onDispose { transfer.cancel() } }
    if (transferring) {
        val view = LocalView.current
        DisposableEffect(view) {
            val previous = view.keepScreenOn
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = previous }
        }
        LaunchedEffect(transfer) {
            try {
                val video = transfer.download(store,title,stream,current) { bytes,total -> progress = bytes to total }
                result = "Salvo em Biblioteca › Downloads  ·  " + size(video.bytes)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: SaveFailure) {
                result = failure.issue.message
            } catch (_: Exception) {
                result = SaveIssue.FAILED.message
            } finally { transferring = false }
        }
    }
    Sheet("Baixar para esta TV") {
        Text(title, color = mint, fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        when {
            !direct || result != null -> {
                Text(result ?: SaveIssue.FORMAT.message, color = dim)
                Action("Fechar",close)
            }
            transferring -> {
                val (bytes,total) = progress
                val fraction = if (total > 0) (bytes.toDouble()/total).toFloat().coerceIn(0f,1f) else 0f
                Text(if (total > 0) "${(fraction*100).toInt()}%  ·  ${size(bytes)} de ${size(total)}"
                    else "Abrindo arquivo…", color = Color.White)
                Box(Modifier.fillMaxWidth().height(6.dp).background(Color(0xff354556))) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(mint))
                }
                Text("Mantenha esta tela aberta. Sair interrompe o download.", color = dim)
                Action("Cancelar") { transfer.cancel(); close() }
            }
            else -> {
                Text(stream.addonName.take(60) + (stream.behaviorHints?.videoSize?.takeIf { it > 0 }
                    ?.let { "  ·  " + size(it) } ?: ""), color = Color.White)
                Text("Espaço livre  ·  " + (free?.let(::size) ?: "…") + "     Reserva  ·  1 GB", color = dim)
                Text("Use fontes autorizadas. Somente o arquivo de vídeo e as faixas incorporadas serão salvos neste perfil. Mantenha esta tela aberta até terminar.", color = dim)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Action("Iniciar download") { transferring = true }
                    Button(onClick = close) { Text("Voltar") }
                }
            }
        }
    }
}

@Composable
internal fun OfflineShelf(store: LocalVideos, close: () -> Unit, onFrame: (() -> Unit)? = null) {
    var refresh by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf<LocalVideo?>(null) }
    var remove by remember { mutableStateOf<LocalVideo?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val tasks = rememberCoroutineScope()
    val files by produceState<List<LocalVideo>?>(null,store,refresh) {
        value = withContext(Dispatchers.IO) { store.list() }
    }
    val selected = playing
    val deleting = remove
    when {
        selected != null -> OfflinePlayer(selected, onFrame, { playing = null }, {
            playing = null
            error = "Não foi possível reproduzir este arquivo na TV."
        })
        deleting != null -> Sheet("Remover o download?") {
            Text(deleting.title, color = Color.White)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Action("Voltar") { remove = null }
                Button(onClick = {
                    remove = null
                    tasks.launch {
                        val ok = withContext(Dispatchers.IO) { store.remove(deleting) }
                        if (!ok) error = "Não foi possível excluir o arquivo."
                        refresh++
                    }
                }) { Text("Remover da TV") }
            }
        }
        else -> Sheet("Downloads") {
            val list = files
            if (list.isNullOrEmpty()) {
                Text(if (list == null) "Lendo arquivos…" else
                    "Para salvar um vídeo, abra as fontes de um filme ou episódio, escolha Baixar e selecione a fonte.",color = dim)
            } else {
                Text("${list.size} na TV  ·  ${size(list.sumOf { it.bytes })}  ·  Reprodução local",color = mint)
            }
            error?.let { Text(it, color = dim) }
            Action("Fechar",close)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp),contentPadding = PaddingValues(10.dp)) {
                items(list.orEmpty(),key = { it.folder.name }) { item ->
                    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { playing = item; error = null }, modifier = Modifier.weight(1f)) {
                            Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Text(size(item.bytes),color = dim)
                        Button(onClick = { remove = item }) { Text("Remover") }
                    }
                }
            }
        }
    }
}

// No HTTP fallback, external subtitles, add-on requests or telemetry for local playback.
@Composable
private fun OfflinePlayer(item: LocalVideo, onFrame: (() -> Unit)?, done: () -> Unit, failed: () -> Unit) {
    val context = LocalContext.current
    val position by produceState<Long?>(null,item) { value = withContext(Dispatchers.IO) { item.position() } }
    val start = position ?: return
    val player = remember(item) {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(FileDataSource.Factory()))
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000)
            .setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT,true)
            .build()
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() { onFrame?.invoke() }
            override fun onPlayerError(error: PlaybackException) = failed()
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) done() }
        }
        player.addListener(listener)
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(item.file)),start)
        player.prepare()
        player.playWhenReady = true
        onDispose {
            val saved = if (player.playbackState == Player.STATE_ENDED) 0 else player.currentPosition
            player.removeListener(listener)
            player.release()
            CoroutineScope(Dispatchers.IO).launch { item.remember(saved) }
        }
    }
    AndroidView(factory = { ctx ->
        val view = LayoutInflater.from(ctx).inflate(R.layout.offline_video_player, null, false) as PlayerView
        view.player = player
        view.setShowSubtitleButton(true)
        view.post { view.requestFocus() }
        view
    }, modifier = Modifier.fillMaxSize().background(Color.Black))
}
