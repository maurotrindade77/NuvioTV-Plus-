package com.nuvio.tv.core.offline

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ForwardingTrackOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

// Adapted from Nuvio-PlusMobile's OfflineVideo.kt (5db7e6e94). Probe only local bytes,
// including indexes at EOF. A successful probe does not guarantee a hardware decoder.
@OptIn(UnstableApi::class)
internal fun hasOfflineMedia(file: File): Boolean = try {
    RandomAccessFile(file, "r").use { source ->
        val length = source.length()
        var remaining = 32L * 1024 * 1024
        val reader = DataReader { bytes, offset, count ->
            if (remaining <= 0) throw IOException("Offline probe budget exceeded")
            source.read(bytes, offset, minOf(remaining, count.toLong()).toInt()).also {
                if (it > 0) remaining -= it
            }
        }
        fun inputAt(position: Long): DefaultExtractorInput {
            if (position !in 0L until length) throw EOFException()
            source.seek(position)
            return DefaultExtractorInput(reader, position, length)
        }

        val extractors = DefaultExtractorsFactory().createExtractors()
        try {
            val extractor = extractors.firstOrNull {
                try {
                    it.sniff(inputAt(0))
                } catch (_: EOFException) {
                    // A short clip may still be recognized by another extractor.
                    false
                }
            } ?: return false
            val tracks = OfflineTracks()
            extractor.init(tracks)
            val seek = PositionHolder()
            var input = inputAt(0)
            repeat(2048) {
                when (extractor.read(input, seek)) {
                    Extractor.RESULT_SEEK -> input = inputAt(seek.position)
                    Extractor.RESULT_END_OF_INPUT -> return tracks.ready
                }
                if (tracks.ready) return true
            }
            false
        } finally {
            extractors.forEach { it.release() }
        }
    }
} catch (_: IOException) {
    false
} catch (_: RuntimeException) {
    false
}

@OptIn(UnstableApi::class)
private class OfflineTracks : ExtractorOutput {
    private var complete = false
    private var hasVideoTrack = false
    private var videoSample = false
    private var audioSample = false
    private var encrypted = false

    // A clear audio track alone must not qualify a protected or empty video track.
    val ready get() = complete && !encrypted && (if (hasVideoTrack) videoSample else audioSample)

    override fun endTracks() { complete = true }
    override fun seekMap(seekMap: SeekMap) = Unit
    override fun track(id: Int, type: Int): TrackOutput {
        if (type != C.TRACK_TYPE_VIDEO && type != C.TRACK_TYPE_AUDIO) return DiscardingTrackOutput()
        val video = type == C.TRACK_TYPE_VIDEO
        if (video) hasVideoTrack = true
        return object : ForwardingTrackOutput(DiscardingTrackOutput()) {
            private var recognized = false
            override fun format(format: Format) {
                if (format.drmInitData != null || format.cryptoType != C.CRYPTO_TYPE_NONE) encrypted = true
                recognized = if (video) MimeTypes.isVideo(format.sampleMimeType)
                             else MimeTypes.isAudio(format.sampleMimeType)
            }

            override fun sampleMetadata(
                timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?
            ) {
                if (cryptoData != null || flags and C.BUFFER_FLAG_ENCRYPTED != 0) encrypted = true
                if (recognized && size > 0) {
                    if (video) videoSample = true else audioSample = true
                }
            }
        }
    }
}
