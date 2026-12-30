package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.data.local.*
import java.util.UUID

/** Monotonic offset within one visit. Only fixed labels and numbers cross this boundary. */
internal class IncidentRecorder(private val session: String, private val save: (TvIncident)->Unit) {
    private val before=ArrayDeque<IncidentLine>()
    private val lines=mutableListOf<IncidentLine>()
    private var start=-1L
    private var lastSaved=-1L
    private var wall=0L
    private var reason=""
    val active get()=start>=0
    fun accepts(now: Long) = active && now - start <= 30_000
    fun add(now: Long, fact: String, attempt: Long, trigger: Boolean=false, heartbeat: Boolean=false) {
        while (before.isNotEmpty() && (before.first().ms<now-120000 || before.size>=64)) before.removeFirst()
        // The first callback after the deadline may itself be a new trigger.
        // Close the previous record before testing the new event for admission.
        if (active && now-start > 30_000) {
            flush(now, false)
            start = -1
        }
        val row=IncidentLine(now,fact.take(168),attempt)
        if (!active && trigger) {
            start=now
            wall=System.currentTimeMillis()
            reason=row.fact
            lines.addAll(before.map { it.copy(ms=it.ms-now) })
        }
        before.addLast(row)
        if (!active) return
        val ended=now-start>=30000
        if (now-start<=30000) append(row)
        if (ended || trigger || !heartbeat || now-lastSaved>=5000) flush(now,!ended)
        if (ended) start=-1
    }
    private fun append(line: IncidentLine) {
        if (lines.size==96) {
            // Drop routine samples first, retaining the original trigger and subsequent faults.
            val index = lines.indexOfFirst { it.fact.startsWith("S ") }.takeIf { it >= 0 }
                ?: lines.indexOfFirst { it.ms < 0 }.takeIf { it >= 0 } ?: 1
            lines.removeAt(index)
        }
        lines.add(line.copy(ms=(line.ms-start).coerceAtMost(30000)))
    }
    private fun flush(now: Long, partial: Boolean) {
        lastSaved=now
        save(TvIncident("$session-$start",wall,reason,partial,lines.toList(), com.nuvio.tv.BuildConfig.VERSION_CODE))
        if (!partial) lines.clear()
    }
    fun finish(now: Long, why: String) {
        if (active) {
            append(IncidentLine(now,why,lines.lastOrNull()?.attempt ?: 0))
            flush(now,now-start<30000)
        }
        start=-1
        lines.clear()
        before.clear()
    }
}

/** A missing counter is unknown. Counter divergence is an observation, never a command. */
internal class OutputProbe {
    private fun advances(value: Int?, previous: Int?) = value != null && previous != null && value > previous
    private var last=-1L
    private var position=0L
    private var video: Int?=null
    private var audio: Int?=null
    private var clockSince=0L
    private var videoSince=0L
    private var audioSince=0L
    private var stage=0
    private var reported=false
    fun reset() { last=-1; stage=0; reported=false }
    fun sample(now: Long,pos: Long,running: Boolean,v: Int?,a: Int?,clockStalled: Boolean?=null,
               liveHls: Boolean=false): String? {
        if (!running) { reset(); return null }
        if (last<0 || now-last !in 0..2500 || (!liveHls && pos<position-250) || v!=null && v<(video?:0) || a!=null && a<(audio?:0)) {
            reset()
            clockSince=now
            audioSince=now
            videoSince=now
            position=pos
        }
        last=now
        if (v==null || video!=v) videoSince=now
        if (a==null || audio!=a) audioSince=now
        // A sliding HLS window can clamp its relative position to zero for seconds.
        // A new playlist alone never proves playout. Preserve the per-track warnings.
        val outputProgress = liveHls && (advances(v, video) || advances(a, audio))
        audio=a
        video=v
        if (pos>position+250 || outputProgress) {
            position=pos
            clockSince=now
            stage=0
        }
        if (now-videoSince<5000 && now-audioSince<5000) reported=false
        return when {
            clockStalled!=false && now-clockSince>=12000 && stage==1 -> { stage=2; "CLOCK_12" }
            clockStalled!=false && now-clockSince>=5000 && stage==0 -> { stage=1; "CLOCK_5" }
            !reported && now-videoSince>=5000 && a!=null && now-audioSince<2000 -> { reported=true; "VIDEO_UNCERTAIN" }
            !reported && now-audioSince>=5000 && v!=null && now-videoSince<2000 -> { reported=true; "AUDIO_UNCERTAIN" }
            else -> null
        }
    }
}

internal class PlaybackIncidents(private val c: PlayerRuntimeController) {
    private val tools get()=c.playerSettingsDataStore.tvTools
    private var version=-1L
    private var recorder: IncidentRecorder?=null
    private val probe=OutputProbe()
    private var lastSample=-1L
    private var lastAttempt=-1L
    private var lastVideo:Int?=null
    private var lastAudio:Int?=null
    private var firstVideo=false
    private var firstAudio=false
    private var advancing=-1L
    private var reported=false
    private var media: ((ToolOutcome)->Unit)?=null
    private var lastIssue=-1L
    var lastAction: TraceRecoveryAction?=null
        private set
    private val attempt get()=c.attemptDiagnostics.current(c.playbackHttpConsent.generation)?.id ?: 0L
    private fun current(): IncidentRecorder? {
        if (version!=tools.revision || !c.playerSettingsDataStore.currentUsageOwner(c.usageScope) || !tools.allowed(c.usageScope)) {
            recorder=null
            media=null
            probe.reset()
            if (!c.playerSettingsDataStore.currentUsageOwner(c.usageScope) || !tools.allowed(c.usageScope)) return null
        }
        val epoch=tools.revision
        version=epoch
        return recorder ?: IncidentRecorder(c.attemptDiagnostics.sessionId) {
            tools.save(c.usageScope,it,epoch)
        }.also { recorder=it }
    }
    fun signal(label: String, problem: Boolean=false): Boolean {
        val target=current() ?: return false
        val now=SystemClock.elapsedRealtime()
        if (problem && !target.accepts(now)) {
            firstAudio=false
            firstVideo=false
            advancing=-1
            reported=false
            lastIssue=now
        }
        target.add(now,label,attempt,problem)
        return true
    }
    fun opening(media3: Boolean) {
        mediaResult(ToolOutcome.CANCEL)
        invalidate("OPEN "+if (media3) "MEDIA3" else "MPV")
        if (media3 && recorder!=null) media=tools.start(c.usageScope,c.currentAddonSourceKey,ToolStage.MEDIA)
    }
    fun mediaResult(outcome: ToolOutcome) { media?.invoke(outcome); media=null }
    fun invalidate(why: String) {
        probe.reset()
        advancing=-1
        lastVideo=null
        lastAudio=null
        c.currentLog()?.let {
            it.interruptFlow()
            it.observation(why)
        }
        signal(why)
    }
    fun action(value: TraceRecoveryAction, wait: Long?) {
        c.currentLog()?.action(value,wait)
        lastAction=value
        signal("AUTO ${value.name} ${wait?:0} bufferMs=${c._exoPlayer?.totalBufferedDuration ?: "?"}",value!=TraceRecoveryAction.STABLE_PROGRESS)
    }
    fun error(e: PlaybackTraceFailure, ahead: Long?) {
        mediaResult(if(e.cause==TraceCause.TIMEOUT) ToolOutcome.TIMEOUT else ToolOutcome.FAILURE)
        signal("${e.resource.name} ${e.cause.name} ${e.http?:0} bufferMs=${ahead ?: "?"}",true)
    }
    fun sample(player: ExoPlayer?, pos: Long, playing: Boolean, buffering: Boolean) {
        val now=SystemClock.elapsedRealtime()
        if (now-lastSample<950 && lastSample>=0) return
        val gap=now-lastSample
        lastSample=now
        val target=current() ?: return
        val id=attempt
        val tunnel=c.tunneledFirstFrameAssumed || player?.isTunnelingEnabled==true
        val video=if(tunnel) null else player?.videoDecoderCounters?.run { ensureUpdated(); renderedOutputBufferCount }
        val audio=if(tunnel) null else player?.audioDecoderCounters?.run { ensureUpdated(); renderedOutputBufferCount }
        val valid=playing && !c.userPausedManually && !c.isInBackground && !buffering &&
            player?.playbackSuppressionReason==Player.PLAYBACK_SUPPRESSION_REASON_NONE
        if (id!=lastAttempt || gap>2500) {
            probe.reset()
            lastAttempt=id
            lastVideo=null
            lastAudio=null
            advancing=-1
            if (gap>2500 && gap<60000) target.add(now,"GAP $gap",id)
        }
        val state=when {
            c.userPausedManually -> "PAUSE"
            player?.playbackState==Player.STATE_ENDED -> "END"
            player!=null && player.playbackSuppressionReason!=0 -> "SUPPRESSED"
            !c.hasRenderedFirstFrame -> "OPEN"
            buffering -> "BUFFER"
            playing -> "PLAY"
            else -> "WAIT"
        }
        val v=video!=null && lastVideo!=null && video>lastVideo!!
        val a=audio!=null && lastAudio!=null && audio>lastAudio!!
        lastVideo=video
        lastAudio=audio
        val output=if(tunnel) "TUNNEL?" else if(player==null) "MPV?" else "M3"
        val gen=c.playbackHttpConsent.generation
        target.add(now,"S $state $output g=$gen p=$pos b=${player?.totalBufferedDuration?:"?"} v=${video?:"?"} a=${audio?:"?"} bytes=${c.playbackAnalyticsDiagnostics.completedBytes} intent=${player?.playWhenReady?:playing}",id,heartbeat=true)
        c.currentLog()?.let { log ->
            if (valid && v && a) log.jointProgress(now)
            log.sample(now,player,state,pos,video,audio,c.playbackAnalyticsDiagnostics.completedBytes)
        }
        val liveHls = player?.isCurrentMediaItemLive == true &&
            player.currentManifest is androidx.media3.exoplayer.hls.HlsManifest
        val observation=probe.sample(now,pos,valid,video,audio,c.playbackAnalyticsDiagnostics.readyStall,liveHls)
        if (observation != null) {
            c.currentLog()?.observation(observation)
            signal(observation,observation=="CLOCK_5")
        }
        if (!target.active || reported) return
        if (v && !firstVideo) { firstVideo=true; target.add(now,"VIDEO",id) }
        if (a && !firstAudio) { firstAudio=true; target.add(now,"AUDIO",id) }
        if (!valid || (!v && player?.videoFormat!=null) || (!a && player?.audioFormat!=null) || !(a||v)) advancing=-1
        else if (advancing<0) advancing=now
        else if (now-advancing>=3000) {
            reported=true
            c.currentLog()?.observation("OUTPUT ${now-lastIssue} ms CONTINUITY_UNKNOWN")
            target.add(now,"OUTPUT ${now-lastIssue} CONTINUITY_UNKNOWN",id)
        }
    }
    fun close(reason: String) {
        mediaResult(ToolOutcome.CANCEL)
        recorder?.finish(SystemClock.elapsedRealtime(),reason)
        recorder=null
        probe.reset()
        lastAction=null
    }
}
