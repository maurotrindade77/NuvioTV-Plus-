"""Disposable FullDebug experiment. Never add a request or delay a media read.
Only defer the first start after a target partition has actually been identified.
This is not a production policy for cancellation, backgrounding or track changes.
"""
from pathlib import Path
import os

if not all(os.getenv(k)==v for k,v in {
    'GITHUB_ACTIONS':'true','TCL_LAB_STAGE':'c27gate',
    'TCL_UNSIGNED_RELEASE':'false','TCL_ANDROID_FIXTURES_ONLY':'true',
    'GITHUB_REF':'refs/heads/nuviotv-tv-p755',
}.items()) or os.getenv('C17_LAB') not in ('repair-R','repair-T'):
    raise SystemExit('Only available to the controlled startup trials')

root=Path('app/src/main/java/com/nuvio/tv/ui/screens/player')
overlap=root/'HlsLiveOverlap.kt'
s=overlap.read_text()
marker='@Volatile var onMatch: (() -> Unit)? = null'
assert s.count(marker)==1
s=s.replace(marker,marker+'''
        @Volatile var testingPartition = false''')
marker='val sizes = group.map { it.length }'
assert s.count(marker)==1
s=s.replace(marker,'''testingPartition = true
            android.util.Log.i("C21Clock","partitionAt=${android.os.SystemClock.elapsedRealtime()} bytes=$length")
            '''+marker)
marker='onMatch?.invoke()'
assert s.count(marker)==1
s=s.replace(marker,'''android.util.Log.i("C21Clock","confirmedAt=${android.os.SystemClock.elapsedRealtime()} callback=${onMatch!=null}")
                    onMatch?.invoke()
                } else {
                    testingPartition = false''')
overlap.write_text(s)
src=root/'PlayerRuntimeControllerInitialization.kt'
s=src.read_text()
marker='.setLoadControl(loadControl)'
assert s.count(marker)==2
s=s.replace(marker,'.setLoadControl(c27Control(loadControl, liveHandoff?.proof))')
s+='''
private fun c27Control(
    original: androidx.media3.exoplayer.LoadControl, proof: HlsLiveOverlap.Proof?
): androidx.media3.exoplayer.LoadControl {
    if (proof == null) return original
    return object : androidx.media3.exoplayer.LoadControl by original {
        // Kotlin "by" does not forward Java default methods. Keep the C26
        // allocator, player registration, tracks, preloading and buffer policy.
        override fun onPrepared(playerId: androidx.media3.exoplayer.analytics.PlayerId) =
            original.onPrepared(playerId)
        override fun onStopped(playerId: androidx.media3.exoplayer.analytics.PlayerId) =
            original.onStopped(playerId)
        override fun onReleased(playerId: androidx.media3.exoplayer.analytics.PlayerId) =
            original.onReleased(playerId)
        override fun onTracksSelected(
            parameters: androidx.media3.exoplayer.LoadControl.Parameters,
            trackGroups: androidx.media3.exoplayer.source.TrackGroupArray,
            trackSelections: Array<out androidx.media3.exoplayer.trackselection.ExoTrackSelection?>
        ) = original.onTracksSelected(parameters, trackGroups, trackSelections)
        override fun getBackBufferDurationUs(playerId: androidx.media3.exoplayer.analytics.PlayerId) =
            original.getBackBufferDurationUs(playerId)
        override fun retainBackBufferFromKeyframe(playerId: androidx.media3.exoplayer.analytics.PlayerId) =
            original.retainBackBufferFromKeyframe(playerId)
        override fun shouldContinueLoading(parameters: androidx.media3.exoplayer.LoadControl.Parameters) =
            original.shouldContinueLoading(parameters)
        override fun shouldContinuePreloading(
            timeline: androidx.media3.common.Timeline,
            mediaPeriodId: androidx.media3.exoplayer.source.MediaSource.MediaPeriodId,
            bufferedPositionUs: Long
        ) = original.shouldContinuePreloading(timeline, mediaPeriodId, bufferedPositionUs)
        private var allowed = false
        private var since = -1L
        override fun shouldStartPlayback(parameters: androidx.media3.exoplayer.LoadControl.Parameters): Boolean {
            val ready = original.shouldStartPlayback(parameters)
            if (!ready || allowed) return ready
            val time = android.os.SystemClock.elapsedRealtime()
            if (proof.testingPartition && proof.onMatch != null) {
                if (since < 0L) {
                    since = time
                    android.util.Log.i("C21Clock","gateAt=$time waiting=true")
                }
                if (time - since < 1200L) return false
            }
            allowed = true
            android.util.Log.i("C21Clock","gateAt=$time waiting=false elapsed=${if (since<0L) 0L else time-since} callback=${proof.onMatch!=null}")
            return true
        }
    }
}
'''
src.write_text(s)
