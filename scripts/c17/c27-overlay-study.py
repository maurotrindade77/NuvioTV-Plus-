"""Disposable FullDebug counterfactual. Keep the existing loading cover through
the first, provisional surface frame. Never change seek, playback, sound or speed.
This experiment does not cover manual pause, tunneled playback or disabled UI.
"""
from pathlib import Path
import os

if not all(os.getenv(k)==v for k,v in {
    'GITHUB_ACTIONS':'true',
    'TCL_UNSIGNED_RELEASE':'false','TCL_ANDROID_FIXTURES_ONLY':'true',
    'GITHUB_REF':'refs/heads/nuviotv-tv-p755',
}.items()) or (os.getenv('TCL_LAB_STAGE'), os.getenv('C17_LAB')) not in (
        ('c27cover','repair-W'),('c27gate','repair-T')):
    raise SystemExit('Only the isolated TV fixture job may run this experiment')

src = Path('app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerRuntimeControllerInitialization.kt')
code = src.read_text()
def replace(a,b):
    global code
    if code.count(a)!=1:
        raise RuntimeError(a)
    code=code.replace(a,b)

replace('var handoff = liveHandoff','''var handoff = liveHandoff
                var pendingCover = false''')
replace('finishExoFirstFrameLoading(this@apply, "first_frame_rendered")','''if (liveHandoff?.proof != null && _uiState.value.showLoadingOverlay &&
                            !isTunneledPlayback && !userPausedManually && !isPlaying) {
                            pendingCover = true
                            android.util.Log.i("C21Clock","cover=held")
                        } else {
                            pendingCover = false
                            finishExoFirstFrameLoading(this@apply, "first_frame_rendered")
                        }''')
replace('''if (isPlaying) {
                            finishSpontaneousRefill()''','''if (isPlaying) {
                            if (pendingCover && handoff == null && _uiState.value.pendingSeekPosition == null) {
                                pendingCover = false
                                android.util.Log.i("C21Clock","cover=released")
                                finishExoFirstFrameLoading(this@apply, "first_frame_rendered")
                            }
                            finishSpontaneousRefill()''')
src.write_text(code)
