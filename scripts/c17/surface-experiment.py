"""Emulator-only counterfactual. Recreate the AndroidView node when its remembered View changes."""
import os
from pathlib import Path
import textwrap

def wrapped(src):
    start=src.index('    AndroidView(\n        factory = { playerView },',src.index('private fun ExoPlayerSurface('))
    end=src.index('\n    DisposableEffect(playerView, player)',start)
    return src[:start]+'    androidx.compose.runtime.key(playerView) {\n'+textwrap.indent(src[start:end],'    ')+'    }\n'+src[end:]

if __name__ == '__main__':
    lab=os.getenv('C17_LAB')
    if not (lab in ('surface-X','joint-Y','joint-Z') and os.getenv('TCL_ANDROID_FIXTURES_ONLY')=='true'
            and os.getenv('TCL_UNSIGNED_RELEASE')=='false' and os.getenv('GITHUB_ACTIONS')=='true'):
        raise SystemExit('Restricted to the disposable instrumented comparison')
    screen=Path('app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerScreen.kt')
    if lab in ("surface-X","joint-Z"):
        screen.write_text(wrapped(screen.read_text()))
    if lab in ("joint-Y","joint-Z"):
        target=screen.with_name("PlayerRuntimeController.kt")
        text=target.read_text()
        original="    internal var _exoPlayer: ExoPlayer? = null"
        assert text.count(original)==1
        target.write_text(text.replace(original,"""    private val fixturePlayer = androidx.compose.runtime.mutableStateOf<ExoPlayer?>(
        null, androidx.compose.runtime.referentialEqualityPolicy()
    )
    internal var _exoPlayer: ExoPlayer?
        get() = fixturePlayer.value
        set(value) { fixturePlayer.value = value }"""))
