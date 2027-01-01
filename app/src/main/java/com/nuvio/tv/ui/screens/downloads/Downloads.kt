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
import com.nuvio.tv.data.local.DeviceLocalPlayerPreferences
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import com.nuvio.tv.ui.screens.stream.needsDownloadResolve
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
    fun playerPreferences(): DeviceLocalPlayerPreferences
}

private val mint = Color(0xff78eed0)
private val panel = Color(0xff14202c)
private val dim = Color(0xffb9c9db)
private fun size(bytes: Long): String = if (bytes >= 1_000_000_000L)
    String.format(Locale.getDefault(), "%.2f GB", bytes / 1e9)
else String.format(Locale.getDefault(), "%.1f MB", bytes / 1e6)

@Composable
internal fun Downloads(
    profile: Int? = null, title: String = "", stream: Stream? = null,
    resolveDownload: (suspend (Stream) -> Stream?)? = null,
    close: () -> Unit
) {
    val app = LocalContext.current.applicationContext
    val entry = remember(app) {
        EntryPointAccessors.fromApplication(app, DownloadsEntryPoint::class.java)
    }
    val profiles = remember(entry) { entry.profiles() }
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
            if (stream == null) OfflineShelf(videos,close)
            else {
                val mode = remember(entry) { entry.playerPreferences().playbackHttpMode.state }
                val state by mode.collectAsState()
                val policy = state.policy
                if (policy == null) Sheet("Downloads") { Text("Lendo ajustes…", color = dim) }
                else key(stream, policy) {
                    SaveVideo(videos, title, stream, policy, resolveDownload, {
                        profiles.videoOwner() == owner && mode.value.policy === policy
                    }, close)
                }
            }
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
private fun SaveVideo(
    store: LocalVideos, title: String, stream: Stream, policy: PlaybackHttpPolicy,
    resolve: (suspend (Stream) -> Stream?)?, current: () -> Boolean, close: () -> Unit
) {
    var transferring by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(0L to 0L) }
    var speed by remember { mutableLongStateOf(0) }
    val address = remember(stream) { stream.downloadAddress() }
    val resolveFirst = address == null && resolve != null && stream.needsDownloadResolve()
    var httpRequired by remember { mutableStateOf(address?.isHttps == false) }
    var httpConsent by remember { mutableStateOf(false) }
    val ask = httpRequired && policy.mode == PlaybackHttpMode.ASK
    val blocked = httpRequired && policy.mode == PlaybackHttpMode.BLOCK
    val context = LocalContext.current.applicationContext
    val free by produceState<Long?>(null) { value = withContext(Dispatchers.IO) { context.noBackupFilesDir.usableSpace } }
    val transfer = remember(httpConsent) {
        val approved = policy.mode == PlaybackHttpMode.ALLOW || (policy.mode == PlaybackHttpMode.ASK && httpConsent)
        VideoTransfer(allowHttp = { approved && current() })
    }
    val phase by transfer.control.state.collectAsState()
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
                val meter = DownloadRate()
                val source = if (resolveFirst) resolve?.invoke(stream) ?: throw SaveFailure(SaveIssue.FORMAT) else stream
                val video = transfer.download(store,title,source,current) { bytes,total ->
                    speed = meter.update(android.os.SystemClock.elapsedRealtime(), bytes, transfer.control.resumptions)
                    progress = bytes to total
                }
                result = "Salvo em Biblioteca › Downloads  ·  " + size(video.bytes)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: SaveFailure) {
                if (failure.issue == SaveIssue.CONSENT) {
                    httpRequired = true
                    progress = 0L to 0L
                    speed = 0
                } else result = failure.issue.message
            } catch (_: Exception) {
                result = SaveIssue.FAILED.message
            } finally { transferring = false }
        }
    }
    Sheet("Baixar para esta TV") {
        Text(title, color = mint, fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        when {
            (address == null && !resolveFirst) || blocked || result != null -> {
                val issue = when {
                    blocked -> SaveIssue.BLOCKED
                    !stream.behaviorHints?.clearKeys.isNullOrBlank() -> SaveIssue.PROTECTED
                    else -> SaveIssue.FORMAT
                }
                Text(result ?: issue.message, color = dim)
                Action("Fechar",close)
            }
            transferring -> {
                val (bytes,total) = progress
                val fraction = if (total > 0) (bytes.toDouble()/total).toFloat().coerceIn(0f,1f) else 0f
                Text(if (total > 0) "${(fraction*100).toInt()}%  ·  ${size(bytes)} de ${size(total)}"
                    else if (bytes > 0) "${size(bytes)} recebidos  ·  Tamanho total desconhecido"
                    else "Abrindo fonte…", color = Color.White)
                Box(Modifier.fillMaxWidth().height(6.dp).background(Color(0xff354556))) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(mint))
                }
                val rate = speed
                val status = when (phase) {
                    TransferPhase.PAUSED -> "Pausado. Mantenha esta tela aberta para continuar."
                    TransferPhase.INTERRUPTED -> "Conexão interrompida. Retome quando a rede voltar."
                    TransferPhase.PAUSING -> "Pausando…"
                    TransferPhase.RESUMING -> "Conferindo o arquivo na fonte…"
                    else -> if (rate > 0 && bytes < total) {
                        val seconds = (total - bytes) / rate
                        val remaining = if (seconds < 60) "menos de 1 min" else "cerca de ${(seconds + 30) / 60} min"
                        val perSecond = if (rate < 100_000) "${(rate / 1000).coerceAtLeast(1)} kB" else size(rate)
                        "$perSecond/s   ·   Faltam $remaining"
                    } else if (rate > 0) "${size(rate)}/s  ·  Sem previsão de término"
                    else "Estimando velocidade…"
                }
                Text(status, color = mint)
                Text("Sair desta tela cancela o download e apaga a parte incompleta.", color = dim)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    val cancel = { transfer.cancel(); close() }
                    when (phase) {
                        TransferPhase.PAUSABLE -> {
                            Action("Pausar") { transfer.pause() }
                            Button(onClick = cancel) { Text("Cancelar") }
                        }
                        TransferPhase.PAUSED, TransferPhase.INTERRUPTED -> {
                            Action("Retomar download") {
                                speed = 0
                                transfer.control.resume()
                            }
                            Button(onClick = cancel) { Text("Cancelar") }
                        }
                        else -> Action("Cancelar", cancel)
                    }
                }
            }
            else -> {
                Text(stream.addonName.take(60) + (stream.behaviorHints?.videoSize?.takeIf { it > 0 }
                    ?.let { "  ·  " + size(it) } ?: ""), color = Color.White)
                Text("Espaço livre  ·  " + (free?.let(::size) ?: "…") + "     Reserva  ·  1 GB", color = dim)
                Text(if (ask) "Esta fonte usa HTTP sem criptografia. Permitir somente neste download? Mantenha a tela aberta."
                    else "Use fontes autorizadas. Arquivos e transmissões gravadas compatíveis serão salvos neste perfil. Mantenha a tela aberta.", color = dim)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Action(if (ask) "Permitir HTTP e baixar" else "Iniciar download") {
                        if (ask) httpConsent = true
                        transferring = true
                    }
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
    var inProgress by remember(store) { mutableStateOf(false) }
    var largestFirst by remember(store) { mutableStateOf(false) }
    val files by produceState<DownloadShelf?>(null,store,refresh) {
        value = withContext(Dispatchers.IO) { store.shelf() }
    }
    var startOver by remember { mutableStateOf(false) }
    val selected = playing
    val deleting = remove
    when {
        selected != null -> OfflinePlayer(selected, startOver, onFrame, {
            refresh++
            playing = null
        }, {
            // The file may have disappeared or the player saved a newer position.
            refresh++
            playing = null
            error = "Não foi possível reproduzir este arquivo na TV."
        })
        deleting != null -> Sheet("Remover o download?") {
            Text(deleting.title, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("Espaço a liberar  ·  " + size(deleting.bytes), color = mint)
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
            val shelf = files
            val visible = remember(shelf, inProgress, largestFirst) {
                shelf?.visible(inProgress, largestFirst).orEmpty()
            }
            if (shelf == null) {
                Text("Lendo arquivos…", color = dim)
            } else {
                Text("${shelf.rows.size} na TV  ·  ${size(shelf.usedBytes)} usados  ·  ${size(shelf.freeBytes)} livres", color = mint)
            }
            error?.let { Text(it, color = dim) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Action("Fechar",close)
                if (shelf != null && shelf.rows.isNotEmpty()) {
                    Button(onClick = { inProgress = !inProgress }) {
                        Text(if (inProgress) "Mostrar todos" else "Em andamento (${shelf.started})")
                    }
                    Button(onClick = { largestFirst = !largestFirst }) {
                        Text(if (largestFirst) "Mais recentes" else "Maiores primeiro")
                    }
                }
            }
            if (shelf != null && visible.isEmpty()) {
                Text(if (shelf.rows.isEmpty())
                    "Para salvar um vídeo, abra as fontes de um filme ou episódio, escolha Baixar e selecione a fonte."
                    else "Nenhum vídeo em andamento. Selecione Mostrar todos para voltar à lista completa.", color = dim)
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp),contentPadding = PaddingValues(10.dp)) {
                items(visible, key = { it.video.folder.name }) { row ->
                    val item = row.video
                    val position = row.positionMs
                    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { startOver = false; playing = item; error = null }, modifier = Modifier.weight(1f)) {
                            Column {
                                Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (position > 0) {
                                    val t = position / 1000
                                    Text(String.format(Locale.getDefault(), "Continuar em %d:%02d:%02d",
                                        t / 3600, (t / 60) % 60, t % 60), fontSize = 13.sp)
                                }
                            }
                        }
                        if (position > 0) Button(onClick = { startOver = true; playing = item; error = null }) {
                            Text("Do início")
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
private fun OfflinePlayer(item: LocalVideo, startOver: Boolean, onFrame: (() -> Unit)?, done: () -> Unit, failed: () -> Unit) {
    val context = LocalContext.current
    val position by produceState<Long?>(null,item) {
        value = if (startOver) 0L else withContext(Dispatchers.IO) { item.position() }
    }
    val start = position ?: return
    val player = remember(item) {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(FileDataSource.Factory()))
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000)
            .setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT,true)
            .build()
    }
    val bookmark = remember(player) { LocalBookmark(item) }
    LaunchedEffect(player) {
        while (isActive) {
            delay(LocalBookmark.INTERVAL_MS)
            if (player.isPlaying) bookmark.checkpoint(player.currentPosition)
        }
    }
    DisposableEffect(player) {
        var ready = false
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                ready = true
                onFrame?.invoke()
            }
            override fun onPlayerError(error: PlaybackException) = failed()
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (ready && !playWhenReady) bookmark.pause(player.currentPosition)
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) ready = true
                if (state == Player.STATE_ENDED) {
                    bookmark.finish()
                    done()
                }
            }
        }
        player.addListener(listener)
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(item.file)),start)
        player.prepare()
        player.playWhenReady = true
        onDispose {
            bookmark.close(if (ready) player.currentPosition else -1L, player.playbackState == Player.STATE_ENDED)
            player.removeListener(listener)
            player.release()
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
