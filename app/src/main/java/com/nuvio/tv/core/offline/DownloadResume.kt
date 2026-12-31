package com.nuvio.tv.core.offline

import java.io.IOException
import java.io.InputStream
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Request
import okhttp3.Response

internal enum class TransferPhase { RUNNING, PAUSABLE, PAUSING, PAUSED, INTERRUPTED, RESUMING }

/** One foreground download. Only an explicit OK on the TV may start a new request. */
internal class DownloadControl {
    private val phase = MutableStateFlow(TransferPhase.RUNNING)
    val state = phase.asStateFlow()
    private val signal = Semaphore(0)

    @Volatile var resumptions = 0
        private set

    fun pause() = phase.compareAndSet(TransferPhase.PAUSABLE, TransferPhase.PAUSING)

    fun resume() {
        if (phase.compareAndSet(TransferPhase.PAUSED, TransferPhase.RESUMING) ||
            phase.compareAndSet(TransferPhase.INTERRUPTED, TransferPhase.RESUMING)) {
            resumptions++
            signal.release()
        }
    }

    fun cancelWait() = signal.release()

    fun enablePause() { phase.compareAndSet(TransferPhase.RUNNING, TransferPhase.PAUSABLE) }

    fun awaitResume(checkOwner: () -> Unit) {
        phase.value = if (phase.value == TransferPhase.PAUSING) TransferPhase.PAUSED else TransferPhase.INTERRUPTED
        do { checkOwner() } while (!signal.tryAcquire(2, TimeUnit.SECONDS))
        checkOwner()
    }

    fun running() { phase.value = TransferPhase.RUNNING }
}

// Keep the validator and URL in RAM for this transfer only. Never append data based
// on a filename, a weak ETag, a timestamp, or an unverified 200 response.
internal class DownloadInput(
    first: Response,
    private val control: DownloadControl,
    private val checkOwner: () -> Unit,
    private val open: (Request) -> Response
) : InputStream() {
    private var response = first
    private val url = first.request.url
    private val total = first.body.contentLength()
    private val tag = first.headers.values("ETag").singleOrNull()?.takeIf { value ->
        value.length in 3..512 && value.startsWith('"') && value.endsWith('"') &&
            value.substring(1, value.lastIndex).all { it in '!'..'~' && it != '"' } &&
            first.header("Accept-Ranges")?.trim().equals("bytes",true)
    }
    private var source = first.body.byteStream()
    private var received = 0L
    private var remainingResumes = 6
    private var lastResume = 0L

    override fun read(): Int {
        val single = ByteArray(1)
        return if (read(single,0,1) < 0) -1 else single[0].toInt() and 255
    }

    private fun canContinue() = tag != null && remainingResumes > 0 && received >= 12 &&
        received > lastResume && received < total

    override fun read(buffer: ByteArray, offset: Int, len: Int): Int {
        if (len == 0) return 0
        while (true) {
            checkOwner()
            if (canContinue()) control.enablePause()
            if (control.state.value == TransferPhase.PAUSING && canContinue()) reopen()
            val bytes = try {
                source.read(buffer, offset, len)
            } catch (failure: IOException) {
                checkOwner()
                if (!canContinue()) throw failure
                reopen()
                continue
            }
            if (bytes < 0 && canContinue()) {
                reopen()
                continue
            }
            if (bytes > 0) received += bytes
            return bytes
        }
    }

    private fun reopen() {
        checkOwner()
        response.close()
        control.awaitResume(checkOwner)
        remainingResumes--
        lastResume = received
        val request = Request.Builder().url(url)
            .header("Accept-Encoding","identity")
            .header("If-Range",checkNotNull(tag))
            .header("Range","bytes=$received-").build()
        response = open(request)
        if (response.code != 206 || response.request.url != url ||
            response.headers.values("ETag").singleOrNull() != tag ||
            response.headers.values("Content-Range").singleOrNull() != "bytes $received-${total-1}/$total" ||
            response.body.contentLength() != total-received ||
            !response.header("Content-Encoding","identity").equals("identity",true) ||
            response.body.contentType()?.type in setOf("image","text","audio")) {
            throw SaveFailure(SaveIssue.CHANGED)
        }
        source = response.body.byteStream()
        control.running()
    }

    override fun close() = response.close()
}

internal class DownloadRate {
    private var start = -1L
    private var bytesAtStart = 0L
    private var lastPass = 0
    var bytesPerSecond = 0L
        private set
    fun reset() {
        start = -1L
        bytesPerSecond = 0L
    }
    fun update(now: Long, bytes: Long, pass: Int = 0): Long {
        // Progress is throttled. A pause and a resume can occur between two samples.
        if (lastPass != pass) {
            lastPass = pass
            reset()
        }
        if (start < 0 || now < start || bytes < bytesAtStart) {
            bytesAtStart = bytes
            start = now
            bytesPerSecond = 0L
        }
        val elapsed = now - start
        if (elapsed >= 1000L) {
            val sample = ((bytes - bytesAtStart) * 1000.0 / elapsed).toLong()
            bytesPerSecond = if (bytesPerSecond == 0L) sample else (bytesPerSecond * 0.65 + sample * 0.35).toLong()
            start = now
            bytesAtStart = bytes
        }
        return bytesPerSecond
    }
}
