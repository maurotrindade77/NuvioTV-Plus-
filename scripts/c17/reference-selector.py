"""Adapt only the C21 instrumented test. Keep its production selector and assertions intact."""
from pathlib import Path

source, = Path('app/src/androidTest').rglob('C21Remote.kt')
text = source.read_text()
for before, after in [
    ('val rtl = "large" in trial', 'val rtl = "rtl" in trial'),
    ('hazeState=null,modifier=Modifier.fillMaxSize()', 'hazeState=null,modifier=Modifier.fillMaxWidth(0.6f).fillMaxHeight()'),
]:
    assert text.count(before) == 1
    text = text.replace(before, after)
anchor = '    runOnIdle { visible = false;'
assert text.count(anchor) == 1
text = text.replace(anchor, r'''    if (trial.startsWith("panel-selector")) {
        val sizes = listOf(10,2,2,30,5,18,15,12)
        val names = listOf("Sessão Fechada","Torrentio TB","Meteor","AniFrame","PJBR","Fenix Plus","BestCine","Veyra")
        val matrix = sizes.flatMapIndexed { i,n ->
            List(n) { j -> source("Test $j 1080p","Audio POB","$i-$j").copy(addonName=names[i]) }
        }
        focus("ORIGIN")
        runOnIdle { batch = matrix }
        capture("all")
        press("ORIGIN")
        for (i in 0..7) {
            node("option-$i").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        }
        node("option-8").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        waitForIdle()
        assertEquals("\u00007",addon.value)
        capture("distant")
        assertEquals(0,reloads)
        assertEquals(1,selected)
    }
''' + anchor)
source.write_text(text)
