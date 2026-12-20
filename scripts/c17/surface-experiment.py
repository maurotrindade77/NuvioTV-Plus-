"""Emulator-only counterfactual. Recreate the AndroidView node when its remembered View changes."""
import os
from pathlib import Path
import textwrap

def wrapped(src):
    start=src.index('    AndroidView(\n        factory = { playerView },',src.index('private fun ExoPlayerSurface('))
    end=src.index('\n    DisposableEffect(playerView, player)',start)
    return src[:start]+'    androidx.compose.runtime.key(playerView) {\n'+textwrap.indent(src[start:end],'    ')+'    }\n'+src[end:]

if __name__ == '__main__':
    if not (os.getenv('C17_LAB')=='surface-X' and os.getenv('TCL_ANDROID_FIXTURES_ONLY')=='true'
            and os.getenv('TCL_UNSIGNED_RELEASE')=='false' and os.getenv('GITHUB_ACTIONS')=='true'):
        raise SystemExit('Restricted to the disposable instrumented comparison')
    screen=Path('app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerScreen.kt')
    screen.write_text(wrapped(screen.read_text()))
