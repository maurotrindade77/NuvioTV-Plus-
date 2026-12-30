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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
    HTTP("O servidor não disponibilizou o vídeo. Confira a fonte."),
    FAILED("Não foi possível concluir o download. Confira a rede e o espaço disponível.")
}
internal class SaveFailure(val issue: SaveIssue) : IOException(issue.name)
internal data class LocalVideo(val title: String, val file: File, val bytes: Long) {
    val folder get() = file.parentFile!!
    private val bookmark get() = File(folder, "position")
    fun position(): Long = runCatching { bookmark.readText().toLong().coerceAtLeast(0) }.getOrDefault(0L)
    fun remember(position: Long) {
        runCatching { bookmark.writeText(position.coerceAtLeast(0).toString()) }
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
internal class LocalVideos(base: File, scope: LiveScope, private val free: (File) -> Long = { it.usableSpace }) {
    private val directory = File(parent(base,scope.profile), liveOrigin(scope.account + "/" + scope.binding))
    private val extensions = listOf("mp4","mkv","webm")
    private fun read(folder: File): LocalVideo? = runCatching {
        DataInputStream(File(folder,"entry").inputStream().buffered()).use { input ->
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
        }.sortedByDescending { it.file.lastModified() }
    }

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
                out.write(buffer,0,12)
                var received = 12L
                var nextCheck = 0L
                var tick = 0L
                while (true) {
                    check()
                    if (received >= nextCheck) {
                        room(total - received)
                        nextCheck = received + 8 * 1024 * 1024
                    }
                    val n = header.read(buffer)
                    if (n < 0) break
                    if (n.toLong() > total - received) throw SaveFailure(SaveIssue.LENGTH)
                    out.write(buffer,0,n)
                    received += n
                    val now = System.nanoTime()
                    if (tick == 0L || now - tick >= 300_000_000L) {
                        tick = now
                        progress(received, total)
                    }
                }
                if (received != total) throw SaveFailure(SaveIssue.LENGTH)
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
    private val cancelled = AtomicBoolean()
    @Volatile private var active: Call? = null
    fun cancel() {
        cancelled.set(true)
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
            !it.equals("Accept-Encoding",true) && !it.startsWith("If-",true)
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
                val body = response.body ?: throw SaveFailure(SaveIssue.LENGTH)
                if (body.contentType()?.type in setOf("text","image","audio")) throw SaveFailure(SaveIssue.FORMAT)
                store.save(title,body.contentLength(),body.byteStream(),::checkOwner,progress)
            }
        } finally {
            active = null
            client.connectionPool.evictAll()
        }
    }
}
