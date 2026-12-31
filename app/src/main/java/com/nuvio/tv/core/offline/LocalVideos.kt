package com.nuvio.tv.core.offline

import com.nuvio.tv.core.network.bindMediaOrigin
import com.nuvio.tv.core.network.followPlaybackRedirects
import com.nuvio.tv.core.network.withAppDns
import com.nuvio.tv.data.local.LiveScope
import com.nuvio.tv.data.local.liveOrigin
import com.nuvio.tv.domain.model.Stream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.WeakHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

internal const val DISK_MARGIN = 1024L * 1024 * 1024

internal enum class SaveIssue(val message: String) {
    FORMAT("Escolha um arquivo direto MP4, MKV ou WebM em HTTPS, sem proteção de reprodução."),
    SPACE("Espaço insuficiente. É preciso manter 1 GB livre na TV."),
    BUSY("Já existe um download em andamento."),
    LENGTH("O servidor não informou o tamanho completo do arquivo."),
    CHANGED("A fonte não confirmou o mesmo arquivo. Escolha a fonte novamente para baixar do início."),
    HTTP("O servidor não disponibilizou o vídeo. Confira a fonte."),
    FAILED("Não foi possível concluir o download. Confira a rede e o espaço disponível.")
}
internal class SaveFailure(val issue: SaveIssue) : IOException(issue.name)
internal data class LocalVideo(val title: String, val file: File, val bytes: Long) {
    val folder get() = file.parentFile!!
    private val bookmark get() = File(folder, "position")

    fun position(): Long = synchronized(foldersLock) {
        if (!file.isFile || file.length() != bytes) return 0L
        // An immediate reopen can precede the previous player's final disk write.
        synchronized(pendingPositions) { pendingPositions[file]?.let { return it.ms } }
        runCatching {
            val length = bookmark.length()
            if (length !in 1..19) return@runCatching 0L
            val digits = ByteArray(length.toInt())
            DataInputStream(bookmark.inputStream()).use { it.readFully(digits) }
            String(digits, Charsets.US_ASCII).toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        }.getOrDefault(0L)
    }

    fun remember(position: Long) {
        synchronized(pendingPositions) { pendingPositions[file] = PendingPosition(position.coerceAtLeast(0)) }
        flushPosition()
    }

    internal fun flushPosition() = synchronized(foldersLock) {
        val latest = synchronized(pendingPositions) { pendingPositions[file] } ?: return@synchronized
        val temp = File(folder, "position.tmp")
        try {
            if (file.isFile && file.length() == bytes) {
                FileOutputStream(temp).use {
                    it.write(latest.ms.toString().toByteArray())
                    it.fd.sync()
                }
                // Same-directory rename on Android. On failure leave the previous C52 file intact.
                temp.renameTo(bookmark)
            }
        } catch (_: IOException) {
            // A full disk must not interrupt playback or truncate a previous checkpoint.
        } finally {
            temp.delete()
            synchronized(pendingPositions) {
                if (pendingPositions[file] === latest) pendingPositions.remove(file)
            }
        }
        Unit
    }
}

private class PendingPosition(val ms: Long)
private val pendingPositions = mutableMapOf<File, PendingPosition>()
private val playingSessions = WeakHashMap<File, Any>()
private val bookmarkWriter = CoroutineScope(SupervisorJob() + Dispatchers.IO)

// Only the in-memory lock is taken on the player thread. Folder removal and writes share
// the I/O lock, so a stale task cannot recreate a removed file or commit in reverse order.
internal class LocalBookmark(
    private val item: LocalVideo,
    private val writer: CoroutineScope = bookmarkWriter
) {
    companion object { const val INTERVAL_MS = 15_000L }

    private val session = Any()

    init {
        synchronized(pendingPositions) {
            // Replace the weak key too when a new list returns an equal File instance.
            playingSessions.remove(item.file)
            playingSessions[item.file] = session
        }
    }

    fun checkpoint(position: Long) = save(position, terminal = false)
    fun pause(position: Long) = save(position, terminal = false)
    fun finish() = save(0L, terminal = true)
    fun close(position: Long, ended: Boolean = false) = save(if (ended) 0L else position, terminal = true)

    private fun save(position: Long, terminal: Boolean) {
        synchronized(pendingPositions) {
            if (playingSessions[item.file] !== session) return
            if (terminal) playingSessions.remove(item.file)
            if (position < 0) return
            pendingPositions[item.file] = PendingPosition(position)
        }
        writer.launch { item.flushPosition() }
    }
}

internal fun Stream.downloadAddress(): HttpUrl? {
    if (serverTarget != null || clientResolve != null || !externalUrl.isNullOrBlank() ||
        !ytId.isNullOrBlank() || !behaviorHints?.clearKeys.isNullOrBlank() ||
        !nzbUrl.isNullOrBlank() || declaredType?.lowercase() in setOf("hls","dash","live","tv","channel")) return null
    val address = url?.toHttpUrlOrNull() ?: return null
    if (!address.isHttps || address.username.isNotEmpty() || address.password.isNotEmpty() ||
        address.encodedPath.substringAfterLast('.').lowercase() in setOf("mpd","m3u8","m3u","ts","ism","torrent")) return null
    return address
}

private val waiting = AtomicBoolean()
private val foldersLock = Any()
private fun parent(base: File, profile: Int) = File(base, "local-video-v1/$profile")

internal fun clearLocalVideos(base: File, profile: Int) {
    synchronized(foldersLock) { parent(base,profile).deleteRecursively() }
}

// Keep media in noBackupFilesDir. Metadata contains no headers, URLs, add-on keys or account names.
internal data class DownloadRow(val video: LocalVideo, val positionMs: Long)

internal class DownloadShelf(val rows: List<DownloadRow>, val freeBytes: Long) {
    val usedBytes = rows.sumOf { it.video.bytes }
    val started = rows.count { it.positionMs > 0L }

    fun visible(inProgress: Boolean, largestFirst: Boolean): List<DownloadRow> {
        val selection = if (inProgress) rows.filter { it.positionMs > 0L } else rows
        return if (largestFirst) selection.sortedByDescending { it.video.bytes } else selection
    }
}

internal class LocalVideos(private val base: File, scope: LiveScope, private val free: (File) -> Long = { it.usableSpace }) {
    private val directory = File(parent(base,scope.profile), liveOrigin(scope.account + "/" + scope.binding))
    private val extensions = listOf("mp4","mkv","webm")
    private fun read(folder: File): LocalVideo? = runCatching {
        DataInputStream(File(folder,"entry").inputStream().buffered(640)).use { input ->
            val suffix = input.readUTF()
            require(suffix in extensions)
            val file = File(folder,"video.$suffix")
            val expected = input.readLong()
            require(expected > 0 && file.isFile && file.length() == expected)
            LocalVideo(input.readUTF(), file, expected)
        }
    }.getOrNull()

    fun list(): List<LocalVideo> = synchronized(foldersLock) {
        directory.listFiles().orEmpty().mapNotNull { dir ->
            if (dir.name.startsWith(".part-") && !waiting.get()) dir.deleteRecursively()
            if (!dir.name.startsWith("item-")) null else read(dir)
        // A filesystem stat per comparison makes scrolling back to a large shelf expensive.
        }.map { it to it.file.lastModified() }.sortedByDescending { it.second }.map { it.first }
    }

    // One IO pass per refresh. Scrolling, filtering and sorting need no further disk reads.
    fun shelf(): DownloadShelf = DownloadShelf(list().map { DownloadRow(it, it.position()) }, free(base))

    fun remove(item: LocalVideo): Boolean = synchronized(foldersLock) {
        item.folder.parentFile == directory && item.folder.name.startsWith("item-") && item.folder.deleteRecursively()
    }

    private fun room(bytes: Long) {
        if (bytes > free(directory) - DISK_MARGIN) throw SaveFailure(SaveIssue.SPACE)
    }

    fun save(title: String, total: Long, input: InputStream,
             check: () -> Unit, progress: (Long, Long) -> Unit): LocalVideo {
        if (total < 12) throw SaveFailure(SaveIssue.LENGTH)
        if (!waiting.compareAndSet(false,true)) throw SaveFailure(SaveIssue.BUSY)
        val id = UUID.randomUUID().toString()
        val tmp = File(directory,".part-$id")
        try {
            check()
            synchronized(foldersLock) {
                directory.listFiles()?.filter { it.name.startsWith(".part-") }?.forEach { it.deleteRecursively() }
                if (!tmp.mkdirs()) throw SaveFailure(SaveIssue.FAILED)
            }
            room(total)
            val buffer = ByteArray(128 * 1024)
            val header = DataInputStream(input)
            header.readFully(buffer,0,12)
            val suffix = when {
                String(buffer,4,4,Charsets.US_ASCII) == "ftyp" -> "mp4"
                buffer[0] == 0x1a.toByte() && buffer[1] == 0x45.toByte() &&
                    buffer[2] == 0xdf.toByte() && buffer[3] == 0xa3.toByte() -> "mkv"
                else -> throw SaveFailure(SaveIssue.FORMAT)
            }
            val file = File(tmp,"video.$suffix")
            FileOutputStream(file).use { out ->
                // Coalesce short network reads in the existing buffer, including the header.
                // The verified offset includes these bytes even when paused before a flush.
                var buffered = 12
                var received = 12L
                var nextCheck = 0L
                var tick = 0L
                while (true) {
                    check()
                    if (received >= nextCheck) {
                        room(total - received + buffered)
                        nextCheck = received + 8 * 1024 * 1024
                    }
                    val n = header.read(buffer, buffered, buffer.size - buffered)
                    if (n < 0) break
                    if (n.toLong() > total - received) throw SaveFailure(SaveIssue.LENGTH)
                    buffered += n
                    received += n
                    if (buffered == buffer.size) {
                        out.write(buffer, 0, buffered)
                        buffered = 0
                    }
                    val now = System.nanoTime()
                    if (tick == 0L || now - tick >= 300_000_000L) {
                        tick = now
                        progress(received, total)
                    }
                }
                if (received != total) throw SaveFailure(SaveIssue.LENGTH)
                check()
                if (buffered > 0) out.write(buffer, 0, buffered)
                out.fd.sync()
            }
            val label = title.trim().take(180).ifBlank { "Vídeo" }
            DataOutputStream(File(tmp,"entry").outputStream().buffered()).use {
                it.writeUTF(suffix)
                it.writeLong(total)
                it.writeUTF(label)
            }
            val final = File(directory,"item-$id")
            synchronized(foldersLock) {
                check()
                if (file.length() != total || !tmp.renameTo(final)) throw SaveFailure(SaveIssue.FAILED)
            }
            return LocalVideo(label, File(final,file.name),total)
        } finally {
            try { tmp.deleteRecursively() } finally { waiting.set(false) }
        }
    }
}

internal class VideoTransfer {
    val control = DownloadControl()
    fun pause() {
        if (control.pause()) active?.cancel()
    }
    private val cancelled = AtomicBoolean()
    @Volatile private var active: Call? = null
    fun cancel() {
        cancelled.set(true)
        control.cancelWait()
        active?.cancel()
    }

    suspend fun download(store: LocalVideos, title: String, stream: Stream, current: () -> Boolean,
                         progress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        val context = currentCoroutineContext()
        fun checkOwner() {
            context.ensureActive()
            if (!current() || cancelled.get()) throw CancellationException()
        }
        checkOwner()
        val url = stream.downloadAddress() ?: throw SaveFailure(SaveIssue.FORMAT)
        val headers = stream.behaviorHints?.proxyHeaders?.request.orEmpty().filterKeys {
            !it.trim().equals("Accept-Encoding",true) && !it.trim().startsWith("If-",true)
        }
        val client = OkHttpClient.Builder().withAppDns().retryOnConnectionFailure(false)
            .readTimeout(25,TimeUnit.SECONDS).connectTimeout(12,TimeUnit.SECONDS)
            .followPlaybackRedirects().bindMediaOrigin(url, headers).build()
        val request = Request.Builder().url(url).header("Accept-Encoding","identity").build()
        val call = client.newCall(request)
        active = call
        try {
            checkOwner()
            call.execute().use { response ->
                if (response.code != 200 || response.header("Content-Range") != null ||
                    !response.header("Content-Encoding","identity").equals("identity",true)) throw SaveFailure(SaveIssue.HTTP)
                val body = response.body
                if (body.contentType()?.type in setOf("text","image","audio")) throw SaveFailure(SaveIssue.FORMAT)
                DownloadInput(response, control, ::checkOwner) { next ->
                    checkOwner()
                    val resumed = client.newCall(next)
                    active = resumed
                    checkOwner()
                    resumed.execute()
                }.use { input ->
                    store.save(title,body.contentLength(),input,::checkOwner,progress)
                }
            }
        } finally {
            active = null
            client.connectionPool.evictAll()
        }
    }
}
