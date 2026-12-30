package com.nuvio.tv.ui.screens.player

import android.os.Build
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.manifest.DashManifest
import androidx.media3.exoplayer.hls.HlsManifest
import kotlinx.coroutines.Deferred
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.data.local.*


private const val UNKNOWN = "—"
private val safeCodec = Regex("[A-Za-z0-9._+-]{1,64}")
internal fun logToken(value: String?) = usageLabel(value).takeIf { it.matches(safeCodec) } ?: UNKNOWN
private fun Int?.positiveLog() = this?.takeIf { it > 0 }?.toString() ?: UNKNOWN
private fun Long?.timeLog() = this?.takeIf { it >= 0 }?.toString() ?: UNKNOWN

internal fun AttemptTimeline.logAttempt(start: Long): LogAttempt {
    val d = dnsSummary
    val s = summary
    fun count(e: AttemptEvent) = s?.counts?.get(e) ?: 0
    fun first(e: AttemptEvent) = events.firstOrNull { it.kind == e }?.atMs
    return LogAttempt(id, engine.name, startedAtElapsedMs - start, elapsedMs, dns.name,
        d?.observed?.takeUnless { it == AttemptDns.UNOBSERVED }?.name, d?.durationMs,
        d?.issue?.let { "$it / ${d.resource} +${d.failureAtMs.timeLog()} ms" },
        "TLS ${first(AttemptEvent.TLS_END).timeLog()} · HTTP ${s?.firstResponse.timeLog()} / ${s?.finalHeaders.timeLog()} · B1 ${s?.firstByte.timeLog()} ms",
        first(AttemptEvent.FIRST_FRAME), s?.responses ?: 0, s?.misses ?: 0, s?.redirects ?: 0,
        s?.recentStatuses.orEmpty(), count(AttemptEvent.LOAD_ERROR), count(AttemptEvent.LOAD_CANCELED),
        // A VOD command, its discontinuity and its outcomes share the SEEK event type.
        // The last ordinal is cumulative even after the four-entry summary rotates.
        count(AttemptEvent.PLAYER_ERROR), s?.seeks?.lastOrNull()?.ordinal ?: count(AttemptEvent.SEEK),
        s?.clocks?.get(AttemptPhase.WAITING) ?: 0,
        count(AttemptEvent.RECOVERY), lastHlsMiss, mediaDetails)
}

/** Accessed on the player's application thread. No additional timer or request.
 * Keep the previous record until we can fold it into the next preparation. */
internal class PlaybackLogRecorder(private val c: PlayerRuntimeController, val visit: String) {
    private val tools = c.playerSettingsDataStore.tvTools
    private val revision = tools.revision
    private val epoch = tools.logRevision
    private val id = c.attemptDiagnostics.sessionId
    private var attempt = c.attemptDiagnostics.current(c.playbackHttpConsent.generation)
    private val start = attempt?.snapshot(SystemClock.elapsedRealtime())?.startedAtElapsedMs ?: SystemClock.elapsedRealtime()
    private val started = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - start)
    private val cpuStart = android.os.Process.getElapsedCpuTime()
    private val history = PlaybackContext()
    private var flow = VodFlowDiagnostics(::flowFact)
    private val prior = ArrayDeque<LogAttempt>()
    private var oldResponses = 0
    private var oldMisses = 0
    private var oldErrors = 0
    private var oldFailures = 0
    private var oldRedirects = 0
    private var preparations = if (attempt == null) 0 else 1
    private var lastSave = -1L
    private var serial = 0L
    private var firstPlay = false
    private var bufferStart: Long? = null
    private var previousState: Int? = null
    private var buffers = 0
    private var waited = 0L
    private var reopens = 0
    private var sourceChanges = 0
    private var sourceAttempt: Long? = null
    private var timing: SourceTiming? = null
    private var publications = PublicationClock()
    private var pendingList: PublicationClock.Pending? = null
    private var firstProgressFrom: Long? = null
    private var marks = 0
    private var pendingSeek = false
    private var lastSample: Long? = null
    private var windowSample: LogSample? = null
    private var lastWindowNotice: Long? = null
    private var recovered = 0
    private var live = false
    private var protocol = UNKNOWN
    private var observation = PlaybackObservation()
    private var audio = UNKNOWN
    private var videoDecoder = UNKNOWN
    private var audioDecoder = UNKNOWN
    private var subtitle = UNKNOWN
    private var dropped: Int? = null
    private var underruns: Int? = null
    private var manifests = 0
    private var media = 0
    private var keys = 0
    private var initializations = 0
    private var other = 0
    private var lastLoad = UNKNOWN
    private var sequence: Long? = null
    private var window = UNKNOWN
    private var nextFormatAt = 0L
    private var sourceAt: Long? = null
    private var terminal = false
    private var opening = OpeningSamples(start)
    private val milestones = mutableSetOf<String>()
    private var pendingFault: Long? = null
    private var faultAt = 0L
    private var faultPosition = Long.MAX_VALUE
    private var picker: Long? = null
    private val seenPicker = mutableSetOf<String>()

    fun selector(stage: String, count: Int = 0) {
        val now = SystemClock.elapsedRealtime()
        if (stage == "OPEN") {
            seenPicker.clear()
            picker = now
        }
        val at = picker ?: return
        if (seenPicker.add(stage)) fact("PICKER $stage elapsedMs=${now - at} n=$count")
    }

    fun milestone(stage: String, detail: String = "") {
        if (!milestones.add(stage)) return
        val p = c._exoPlayer
        fact("START $stage bufferMs=${p?.totalBufferedDuration.timeLog()} posMs=${p?.currentPosition.timeLog()} $detail")
    }

    private fun outcome(result: String) {
        val id = pendingFault ?: return
        fact("LOAD OUTCOME task=$id $result elapsedMs=${SystemClock.elapsedRealtime() - faultAt}", true)
        pendingFault = null
    }

    fun loaded(id: Long, bytes: Long) {
        if (bytes > 0 && id == pendingFault) outcome("SAME_TASK_COMPLETED")
    }

    private var handoffTarget: Long? = null
    private var appliedTarget: Long? = null
    private var targetSequence: Long? = null
    private var lastVariant: Int? = null

    fun allowed() = revision == tools.revision && epoch == tools.logRevision &&
        c.usageVisit?.let { it.id == visit && it.collecting } == true &&
        c.playerSettingsDataStore.currentUsageOwner(c.usageScope) && tools.allowed(c.usageScope)

    fun sync(record: PlaybackAttemptRecord) {
        if (attempt === record) return
        val now = SystemClock.elapsedRealtime()
        outcome("TRANSITION")
        milestones.clear()
        opening = OpeningSamples(now)
        closeBuffer(now, "TRANSITION", null)
        attempt?.snapshot(now)?.logAttempt(start)?.let { previous ->
            if (prior.size == 7) {
                val old = prior.removeFirst()
                oldResponses += old.responses
                oldMisses += old.misses
                oldErrors += old.playerErrors
                oldFailures += old.failures
                oldRedirects += old.redirects
            }
            prior.addLast(previous)
        }
        timing?.let {
            if (!it.attach(record.id)) finishTiming()
        }
        publications = PublicationClock()
        attempt = record
        flow = VodFlowDiagnostics(::flowFact)
        preparations++
        pendingSeek = false
        previousState = null
        firstPlay = false
        windowSample = null
        lastWindowNotice = null
        sequence = null
        window = UNKNOWN
        lastVariant = null
        lastLoad = UNKNOWN
        handoffTarget = null
        firstProgressFrom = null
        appliedTarget = null
        terminal = false
        protocol = UNKNOWN
        observation = PlaybackObservation()
        audio = UNKNOWN
        subtitle = UNKNOWN
        videoDecoder = UNKNOWN
        audioDecoder = UNKNOWN
        nextFormatAt = 0
        fact("PREPARE #$preparations")
    }

    private fun fact(label: String, incident: Boolean = false, now: Long = SystemClock.elapsedRealtime()) {
        history.event(LogFact(now - start, attempt?.id ?: 0, label.take(200)), incident)
    }

    private fun eligibleVod(p: Player): Boolean =
        firstPlay && !pendingSeek && !terminal && !live && !c.livePlaybackLatched &&
            !c.playbackRecoverySession.continuity.continuousLive && !LivePlaybackUiPolicy.isLiveContentType(c.contentType) &&
            !p.isCurrentMediaItemLive && !p.isCurrentMediaItemDynamic && !p.isPlayingAd &&
            !c.userPausedManually && !c.isInBackground && c.pendingPreviewSeekPosition == null &&
            p.playWhenReady && p.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE

    private fun flowFact(at: Long, label: String) {
        val p = c._exoPlayer ?: return
        val kbps = p.videoFormat?.bitrate?.takeIf { it > 0 }?.div(1000)
        val ui = c.uiState.value
        val sub = when {
            ui.selectedAddonSubtitle != null -> if (ui.isAssSubtitleSelected) "ASS_ADDON" else "ADDON"
            ui.subtitleTracks.any { it.isSelected } -> if (ui.isAssSubtitleSelected) "ASS_TRACK" else "TRACK"
            else -> UNKNOWN
        }
        fact("$label posMs=${p.currentPosition} bufferMs=${p.totalBufferedDuration} load=${p.isLoading}" +
            " visitBytes=${c.usageVisit?.receivedBytes().timeLog()} kbps=${kbps ?: UNKNOWN} sub=$sub",
            incident = true, now = start + at)
    }

    fun interruptFlow() = flow.interrupt(SystemClock.elapsedRealtime() - start)

    fun mark(): Deferred<Boolean>? {
        val now = SystemClock.elapsedRealtime()
        marks++
        fact("USER MARK", true, now)
        return save(now)
    }

    fun sourceRequested() {
        pendingList = null
        finishTiming()
        val now = SystemClock.elapsedRealtime()
        sourceAt = now
        sourceAttempt = attempt?.id
        timing = attempt?.let { SourceTiming(it.id, now) }
        sourceChanges++
        fact("SOURCE REQUEST", true)
    }

    fun phase(phase: SourceTiming.Phase) {
        if (phase != SourceTiming.Phase.RELEASE) milestone(phase.name)
        val active = timing ?: return
        val id = if (phase == SourceTiming.Phase.RELEASE) active.from else attempt?.id ?: return
        active.mark(id, phase, SystemClock.elapsedRealtime())
    }

    fun jointProgress(now: Long) {
        val active = timing ?: return
        val id = attempt?.id ?: return
        if (!active.attach(id)) return
        active.mark(id, SourceTiming.Phase.PAIR, now)
        finishTiming()
    }

    private fun finishTiming() {
        timing?.rows()?.forEach { fact(it, true) }
        timing = null
    }

    fun abortTiming() {
        finishTiming()
        sourceAt = null
        firstProgressFrom = null
    }

    fun command(kind: AttemptEvent) {
        if (kind == AttemptEvent.REOPEN) reopens++
        if (kind == AttemptEvent.REOPEN || kind == AttemptEvent.CONFIRM_SOURCE || kind == AttemptEvent.RELOAD_SOURCES)
            fact(kind.name, true)
    }

    fun action(action: TraceRecoveryAction, wait: Long?) =
        fact("AUTO ${action.name} waitMs=${wait.timeLog()} bufferMs=${c._exoPlayer?.totalBufferedDuration.timeLog()}", action != TraceRecoveryAction.STABLE_PROGRESS)

    fun observation(value: String) {
        if (value.startsWith("DISCONTINUITY ")) interruptFlow()
        if (value.startsWith("SEEK ")) {
            outcome("SEEK")
            pendingSeek = true
        }
        fact(value, value == "CLOCK_5" || value.endsWith("_UNCERTAIN") ||
            value.startsWith("EPISODE CLOCK_WAIT ") || value.startsWith("EPISODE SAME_SOURCE ") ||
            value.startsWith("EPISODE CHOICE "))
    }

    fun error(e: PlaybackTraceFailure, playerError: Boolean, ahead: Long?) {
        if (playerError) {
            outcome("PLAYER_ERROR")
            terminal = true
            c._exoPlayer?.let { player ->
                readTracks(player, SystemClock.elapsedRealtime())
                fact("ERROR FORMAT ${observation.summary(SystemClock.elapsedRealtime())}", true)
            }
        }
        if (!playerError && e.loadId != null) {
            outcome("NEXT_FAULT")
            pendingFault = e.loadId
            faultPosition = c._exoPlayer?.currentPosition ?: Long.MAX_VALUE
            faultAt = SystemClock.elapsedRealtime()
        }
        fact((if (playerError) "PLAYER " else "LOAD ") + e.describe() +
            " frame=${"FRAME" in milestones} bufferMs=${ahead.timeLog()} phase=${if (firstPlay) "PLAYBACK" else "OPENING"} $window", true)
    }

    fun repair(action: String, value: Long) {
        if (action == "received") recovered++
        val unit = when (action) {
            "scheduled", "waiting", "observation" -> "budgetMs"
            "server_wait" -> "waitMs"
            else -> "elapsedMs"
        }
        val buffer = c._exoPlayer?.totalBufferedDuration
        fact("HLS 404 ${logToken(action)} $unit=$value bufferMs=${buffer.timeLog()} seq=${sequence.timeLog()}", true)
    }

    fun wait404(attempt: Int, now: Long, wait: Long, server: Long, liveSegment: Boolean) {
        if (!liveSegment || attempt == 1) pendingList = null
        val estimate = if (liveSegment) publications.estimate(now) else null
        if (estimate != null) pendingList = publications.predict(now)
        fact("HTTP 404 WAIT attempt=$attempt waitMs=$wait serverMs=$server" +
            " nextListEstimateMs=${estimate.timeLog()} seq=${sequence.timeLog()}", true, now)
    }

    fun transport(action: String) {
        fact("MEDIA $action", true)
    }

    fun recovery404(attempt: Int, resource: RejectedMediaResource?, action: String) {
        if (action == "RENEW") pendingList = null
        fact("HTTP 404 ${resource?.name ?: UNKNOWN} attempt=$attempt $action bufferMs=${c._exoPlayer?.totalBufferedDuration.timeLog()}", true)
    }

    fun handoff(status: String, requested: Long?, target: Long?,
                reason: HlsSourceHandoff.Reason? = null, marginMs: Long? = null,
                context: String? = null) {
        targetSequence = sequence
        appliedTarget = target.takeIf { status == "VERIFIED" }
        handoffTarget = target
        if (context != null) fact("SOURCE HLS $context bufferMs=${c._exoPlayer?.totalBufferedDuration.timeLog()}", true)
        val timeline = playerTimelineDefault(status)
        val detail = if (reason == null) "" else " reason=$reason selectedTailMs=${marginMs.timeLog()}"
        fact("SOURCE $status requestedMs=${requested.timeLog()} targetMs=${target.timeLog()}$timeline$detail $window", true)
    }

    private fun playerTimelineDefault(status: String): String {
        if (status != "DEFAULT") return ""
        val player = c._exoPlayer ?: return ""
        val timeline = player.currentTimeline
        val index = player.currentMediaItemIndex
        if (index !in 0 until timeline.windowCount) return ""
        val start = timeline.getWindow(index, androidx.media3.common.Timeline.Window()).defaultPositionMs
        return " defaultMs=${start.timeLog()}"
    }

    fun playing(player: Player) {
        sourceAt?.takeIf { attempt?.id != sourceAttempt }?.let {
            firstProgressFrom = player.currentPosition
            val delta = appliedTarget?.takeIf { sequence != null && sequence == targetSequence }
                ?.let { target -> player.currentPosition - target }
            fact("SOURCE PLAY elapsedMs=" + (SystemClock.elapsedRealtime()-it) + " posMs=" + player.currentPosition +
                " deltaLocalMs=" + (delta ?: "—"), true)
            sourceAt = null
        }
        if (!firstPlay || handoffTarget != null) {
            fact("PLAY posMs=${player.currentPosition} bufferMs=${player.totalBufferedDuration} speed=${player.playbackParameters.speed}")
            handoffTarget = null
        }
        pendingSeek = false
        firstPlay = true
        terminal = false
    }

    fun state(state: Int, player: Player, position: Long, ahead: Long) {
        if (state == previousState) return
        previousState = state
        val now = SystemClock.elapsedRealtime()
        if (!eligibleVod(player)) flow.interrupt(now - start)
        else when (state) {
            Player.STATE_BUFFERING -> flow.buffer(now - start, ahead)
            Player.STATE_READY -> flow.ready(now - start)
            else -> flow.interrupt(now - start)
        }
        if (state == Player.STATE_BUFFERING && firstPlay && player.playWhenReady) {
            if (pendingSeek) {
                fact("SEEK BUFFER posMs=$position bufferMs=$ahead", true, now)
                return
            }
            if (protocol == "HLS") observation.reserve(now, position, player.isLoading)?.let { fact(it, true, now) }
            outcome("WAIT_OBSERVED")
            buffers++
            bufferStart = now
            val offset = player.currentLiveOffset.takeUnless { it == C.TIME_UNSET }
            fact("BUFFER posMs=$position bufferMs=$ahead offsetMs=${offset.timeLog()} $window $lastLoad", true, now)
            if (player.isCurrentMediaItemLive) {
                c.livePlaybackTrace.point(position, ahead, offset, now).transfer?.let { fact(it) }
            }
        } else if (state != Player.STATE_BUFFERING) {
            closeBuffer(now, state.playbackStateName(), ahead)
        }
        if (state == Player.STATE_ENDED) fact("ENDED posMs=$position")
    }

    private fun closeBuffer(now: Long, outcome: String, ahead: Long?) {
        val elapsed = now - (bufferStart ?: return)
        bufferStart = null
        waited += elapsed
        fact("$outcome waitMs=$elapsed bufferMs=${ahead.timeLog()} $window", true, now)
    }

    fun manifest(player: Player) {
        live = live || player.isCurrentMediaItemLive
        when (val m = player.currentManifest) {
            is HlsManifest -> {
                protocol = "HLS"
                val list = m.mediaPlaylist
                val variant = list.baseUri.hashCode()
                val now = SystemClock.elapsedRealtime()
                pendingList?.result(list, now)?.let {
                    fact("HLS LIST $it", true, now)
                    pendingList = null
                }
                publications.applied(list, now)
                observation.applied(now, list.mediaSequence, list.segments.size, list.trailingParts.size,
                    list.durationUs, lastVariant != null && lastVariant != variant)
                sequence = list.mediaSequence
                window = "seq=$sequence n=${list.segments.size} windowMs=${list.durationUs / 1000} disc=${list.discontinuitySequence}"
                if (lastVariant != null && lastVariant != variant) fact("VARIANT $window", true)
                lastVariant = variant
            }
            is DashManifest -> {
                protocol = "DASH"
                window = "periods=${m.periodCount} dynamic=${m.dynamic} windowMs=${m.timeShiftBufferDepthMs.timeLog()}"
            }
        }
    }

    fun completed(type: Int, duration: Long, bytes: Long) {
        when (type) {
            C.DATA_TYPE_MANIFEST -> {
                manifests++
                observation.received(SystemClock.elapsedRealtime())
                phase(SourceTiming.Phase.MANIFEST)
            }
            C.DATA_TYPE_MEDIA -> {
                media++
                phase(SourceTiming.Phase.MEDIA)
            }
            C.DATA_TYPE_MEDIA_INITIALIZATION -> initializations++
            C.DATA_TYPE_DRM -> keys++
            else -> other++
        }
        lastLoad = "${type.dataTypeName()} loadMs=$duration bytes=$bytes"
    }

    fun decoder(video: Boolean, name: String, init: Long, software: Boolean? = null) {
        val value = "${logToken(name)} ($init ms)" + if (software == true) " SW" else ""
        phase(if (video) SourceTiming.Phase.VIDEO else SourceTiming.Phase.AUDIO)
        if (video) videoDecoder = value else audioDecoder = value
        fact((if (video) "VIDEO " else "AUDIO ") + value)
    }

    fun drop(count: Int, elapsedMs: Long = 0L) {
        dropped = (dropped ?: 0) + count
        val p = c._exoPlayer ?: return
        if (p.isPlaying && eligibleVod(p)) flow.drops(SystemClock.elapsedRealtime() - start, count, elapsedMs)
    }

    fun underrun() {
        underruns = (underruns ?: 0) + 1
        fact("AUDIO UNDERRUN", true)
        val p = c._exoPlayer
        if (p != null && p.isPlaying && eligibleVod(p)) {
            flow.underrun(SystemClock.elapsedRealtime() - start)
        }
    }

    fun sample(now: Long, player: ExoPlayer?, state: String, position: Long, video: Int?, sound: Int?, bytes: Long) {
        lastSample?.let { if (now - it > 2500) fact("GAP ${now-it} ms", now = now) }
        lastSample = now
        if (player != null && !firstPlay && "READY" !in milestones && opening.due(now)) {
            val received = c.usageVisit?.receivedBytes()
            val queues = if (player.isTunnelingEnabled) "tunnel" else {
                val v = player.videoDecoderCounters?.queuedInputBufferCount
                val a = player.audioDecoderCounters?.queuedInputBufferCount
                "queuedV=${v ?: UNKNOWN} queuedA=${a ?: UNKNOWN}"
            }
            fact("START FILL ms=${opening.elapsed(now)} visitBytes=${received.timeLog()} " +
                "bufferMs=${player.totalBufferedDuration} loading=${player.isLoading} $queues", now = now)
        }
        if (pendingFault != null && now - faultAt >= 3000L && player?.isPlaying == true &&
            position > faultPosition && bufferStart == null) outcome("PROGRESS_WITHOUT_WAIT")
        if (now >= nextFormatAt && player != null) {
            nextFormatAt = now + 5_000
            refreshFormat(player)
        }
        firstProgressFrom?.let {
            if (player?.isPlaying == true && position > it) {
                fact("SOURCE PROGRESS posMs=$position bufferMs=${player.totalBufferedDuration}", true, now)
                firstProgressFrom = null
            }
        }
        val sample = LogSample(now-start, attempt?.id ?: 0, state, position, player?.totalBufferedDuration,
            video, sound, bytes, sequence, player?.isLoading)
        // An in-buffer seek can leave isPlaying true with no new playing() callback.
        if (pendingSeek && state == "PLAY" && player?.isPlaying == true &&
            c.pendingPreviewSeekPosition == null && c.lastExoSeekAtMs?.let { now - it >= 1_500L } != false
        ) pendingSeek = false
        if (player != null && eligibleVod(player)) {
            val dropCount = if (video != null) player.videoDecoderCounters?.droppedBufferCount else null
            flow.sample(sample, dropCount)
        } else flow.interrupt(now - start)
        val previous = windowSample
        if (live && protocol == "HLS" && previous != null && sample.windowMovedWithOutput(previous) &&
            lastWindowNotice?.let { now - it >= 60_000L } != false) {
            fact("HLS WINDOW OUTPUT seq=$sequence posMs=$position bufferMs=${sample.ahead.timeLog()}", now = now)
            lastWindowNotice = now
        }
        windowSample = sample
        history.sample(sample, duringWait = bufferStart != null)
        val contextEnded = history.until >= 0 && lastSave-start < history.until && now-start >= history.until
        if (lastSave < 0 || now-lastSave >= 30_000 || contextEnded ||
            (history.until >= now-start && now-lastSave >= 5_000)) save(now)
    }

    fun refreshFormat(player: ExoPlayer) {
        manifest(player)
        if (protocol == UNKNOWN) protocol = when (c.currentStreamMimeType) {
            MimeTypes.APPLICATION_M3U8 -> "HLS?"
            MimeTypes.APPLICATION_MPD -> "DASH?"
            else -> logToken(c.currentStreamMimeType?.substringAfter('/'))
        }
        readTracks(player, SystemClock.elapsedRealtime())
    }

    private fun readTracks(player: ExoPlayer, now: Long) {
        val v = player.videoFormat
        val a = player.audioFormat
        val transfer = when (v?.colorInfo?.colorTransfer) {
            C.COLOR_TRANSFER_HLG -> "HLG"
            C.COLOR_TRANSFER_ST2084 -> "PQ"
            C.COLOR_TRANSFER_SDR -> "SDR"
            else -> UNKNOWN
        }
        val detail = if (v == null) "" else {
            val fps = v.frameRate.takeIf { it > 0 }?.toString() ?: UNKNOWN
            "$fps fps · ${logToken(v.sampleMimeType?.substringAfter('/'))} · $transfer · ${v.bitrate.positiveLog()} b/s"
        }
        val renderer = player.videoSize
        val tunnel = player.isTunnelingEnabled || c.tunneledFirstFrameAssumed
        observation.video(now, v?.let { PlaybackObservation.size(it.width, it.height) }, detail,
            PlaybackObservation.size(renderer.width, renderer.height), tunnel)?.let { fact("FORMAT $it", now = now) }
        audio = if (a == null) UNKNOWN else "${logToken(a.language)} · ${logToken(a.sampleMimeType?.substringAfter('/'))} · ${a.channelCount.positiveLog()} ch"
        val ui = c.uiState.value
        val track = ui.subtitleTracks.firstOrNull { it.isSelected || it.index == ui.selectedSubtitleTrackIndex }
        subtitle = if (track == null) UNKNOWN else "${logToken(track.language)} · ${logToken(track.codec)} · ${ui.subtitleDelayMs} ms"
        // Zero reported events requires an observable decoder, not just a Format.
        if (!tunnel) {
            if (dropped == null && player.videoDecoderCounters?.droppedBufferCount == 0) dropped = 0
            if (underruns == null && player.audioDecoderCounters != null) underruns = 0
        }
    }

    fun finish() {
        val now = SystemClock.elapsedRealtime()
        finishTiming()
        outcome("EXIT_UNRESOLVED")
        closeBuffer(now, "EXIT", null)
        save(now, when {
            terminal -> "ERROR / EXIT"
            previousState == Player.STATE_ENDED -> "END"
            else -> "EXIT"
        })
    }

    private fun save(now: Long, end: String? = null): Deferred<Boolean>? {
        if (!allowed()) return null
        val rows = prior.toMutableList()
        attempt?.snapshot(now)?.logAttempt(start)?.let(rows::add)
        val model = usageLabel(Build.MODEL).take(32)
        val device = "$model · API ${Build.VERSION.SDK_INT} · ${if (android.os.Process.is64Bit()) 64 else 32} bit"
        val duration = now - start
        val log = PlaybackLog(id, visit, BuildConfig.VERSION_NAME, device, started, duration,
            if (live || c.livePlaybackLatched || LivePlaybackUiPolicy.isLiveContentType(c.contentType)) "LIVE" else if (c.currentEpisode != null) "EP" else "VOD",
            protocol, end, rows, preparations, history.events(), history.samples(), history.omitted,
            buffers, waited, marks, recovered, observation.summary(now), "$videoDecoder · $audioDecoder", audio, subtitle,
            dropped, underruns, "manifest=$manifests media=$media init=$initializations drm=$keys other=$other $window",
            "CPU " + (android.os.Process.getElapsedCpuTime() - cpuStart) + " ms", duration < history.until || bufferStart != null, ++serial,
            oldResponses, oldMisses, oldErrors, oldRedirects, oldFailures, reopens, sourceChanges)
        val accepted = tools.saveLog(c.usageScope, log, revision, epoch)
        lastSave = now
        return accepted
    }
}

// A cold profile read may legitimately finish after open. A subsequent callback
// can attach to the same visit, never to a new owner or a cleared visit.
internal fun PlayerRuntimeController.currentLog(): PlaybackLogRecorder? {
    if (BuildConfig.FLAVOR != "full") return null
    val visit = usageVisit ?: return null
    val record = attemptDiagnostics.current(playbackHttpConsent.generation) ?: return null
    val old = sessionLog
    if (old != null) {
        if (!old.allowed()) return null
        old.sync(record)
        return old
    }
    if (!visit.collecting || !playerSettingsDataStore.currentUsageOwner(usageScope) ||
        !playerSettingsDataStore.tvTools.allowed(usageScope)) return null
    return PlaybackLogRecorder(this, visit.id).also { sessionLog = it }
}

internal fun LogSample.windowMovedWithOutput(previous: LogSample): Boolean =
    attempt == previous.attempt && state == "PLAY" && previous.state == "PLAY" &&
        at - previous.at in 1..2500 && position < previous.position - 250 &&
        sequence != null && previous.sequence != null && sequence != previous.sequence &&
        ((video ?: -1) > (previous.video ?: Int.MAX_VALUE) || (audio ?: -1) > (previous.audio ?: Int.MAX_VALUE))
