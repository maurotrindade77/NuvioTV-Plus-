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

/** Only an explicit OK may resume a paused or interrupted foreground download. */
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

// A host may cap each response to an open-ended GET. Match the mobile transfer's
// limits to avoid turning maliciously small ranges into an unbounded request loop.
private const val MIN_NONFINAL_BYTES = 64L * 1024
private const val MAX_RANGES = 4096
private val byteRange = Regex("""bytes[ \t]+([0-9]+)-([0-9]+)/([0-9]+|\*)""", RegexOption.IGNORE_CASE)

private fun invalidRange(): Nothing = throw SaveFailure(SaveIssue.CHANGED)

private fun Response.strongTag() = headers.values("ETag").singleOrNull()?.takeIf { value ->
    value.length in 3..512 && value.startsWith('"') && value.endsWith('"') &&
        value.substring(1, value.lastIndex).all { it in '!'..'~' && it != '"' }
}

private data class DownloadSlice(val endExclusive: Long, val total: Long)

private fun Response.slice(start: Long, knownTotal: Long? = null): DownloadSlice {
    val lengths = headers.values("Content-Length")
    val encodings = headers.values("Transfer-Encoding")
    if (lengths.size > 1 || encodings.size > 1 ||
        (encodings.isNotEmpty() && (lengths.isNotEmpty() || !encodings.single().equals("chunked", true))) ||
        headers.values("Content-Encoding").any { !it.equals("identity", true) } ||
        headers.values("Content-Type").size > 1
    ) invalidRange()
    val length = lengths.singleOrNull()?.let { raw ->
        if (!raw.all { it in '0'..'9' }) invalidRange()
        raw.toLongOrNull() ?: invalidRange()
    } ?: body.contentLength()
    if (length < -1L || (body.contentLength() >= 0 && body.contentLength() != length)) invalidRange()
    if (code == 200 && start == 0L && header("Content-Range") == null) {
        return DownloadSlice(length, length)
    }
    if (code != 206) invalidRange()
    val type = header("Content-Type").orEmpty().substringBefore(';').trim().lowercase()
    if (type.startsWith("multipart/") || type.startsWith("text/") || type.startsWith("image/") ||
        "json" in type || "mpegurl" in type || "xml" in type
    ) invalidRange()
    val range = headers.values("Content-Range").singleOrNull()?.let { byteRange.matchEntire(it) }
        ?.groupValues ?: invalidRange()
    if (range[1].toLongOrNull() != start) invalidRange()
    val last = range[2].toLongOrNull() ?: invalidRange()
    // Only a previously measured size and a matching strong tag can resolve '*'.
    val total = (if (range[3] == "*") knownTotal else range[3].toLongOrNull()) ?: invalidRange()
    if (last < start || last >= total || (knownTotal != null && total != knownTotal)) invalidRange()
    val bytes = last + 1 - start
    if (length >= 0 && length != bytes) invalidRange()
    if (last + 1 < total && (bytes < MIN_NONFINAL_BYTES || strongTag() == null)) invalidRange()
    return DownloadSlice(last + 1, total)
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
    private var slice = first.slice(0)
    val total = slice.total
    private var ranges = if (first.code == 206) 1 else 0
    private val tag = first.strongTag()?.takeIf {
        first.code == 206 || first.header("Accept-Ranges")?.trim().equals("bytes", true)
    }
    private var source = first.body.byteStream()
    private var received = 0L
    private var remainingResumes = 6
    private var lastResume = 0L

    override fun read(): Int {
        val single = ByteArray(1)
        return if (read(single,0,1) < 0) -1 else single[0].toInt() and 255
    }

    private fun canContinue() = tag != null && remainingResumes > 0 && ranges < MAX_RANGES && received >= 12 &&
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
            if (bytes < 0) {
                if (response.code == 206 && received != slice.endExclusive) invalidRange()
                if (received == slice.endExclusive && received < total) {
                    // The previous slice is complete, including EOF. This is the next
                    // part of the same transfer, not a retry after a network failure.
                    response.close()
                    requestRange()
                    continue
                }
                if (canContinue()) {
                    reopen()
                    continue
                }
            }
            if (bytes > 0) {
                if (slice.endExclusive >= 0 && bytes > slice.endExclusive - received) invalidRange()
                received += bytes
            }
            return bytes
        }
    }

    private fun reopen() {
        checkOwner()
        response.close()
        control.awaitResume(checkOwner)
        remainingResumes--
        lastResume = received
        requestRange()
        control.running()
    }

    private fun requestRange() {
        checkOwner()
        if (ranges >= MAX_RANGES) invalidRange()
        ranges++
        val request = Request.Builder().url(url)
            .header("Accept-Encoding","identity")
            .header("If-Range",checkNotNull(tag))
            .header("Range","bytes=$received-").build()
        response = open(request)
        if (response.request.url != url || response.strongTag() != tag) invalidRange()
        slice = response.slice(received, total)
        source = response.body.byteStream()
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
