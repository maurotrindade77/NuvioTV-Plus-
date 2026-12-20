package com.nuvio.tv.ui.screens.stream

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.R
import com.nuvio.tv.core.streams.StreamBadgePlacement
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.player.*
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.*

internal fun ComposeContentTestRule.exerciseC21(surface: SourceSurface) {
    val inst = InstrumentationRegistry.getInstrumentation()
    val trial = InstrumentationRegistry.getArguments().getString("trial").orEmpty()
    val rtl = "rtl" in trial
    val profile = 9100+surface.ordinal
    fun source(name: String, detail: String, key: String) = Stream(name,null,detail,
        "https://example.invalid/$key",null,null,null,null,null,"Fixture with an exceptionally long name",null,
        addonSourceKey=key.take(1))
    val a = source("Alpha 1080p","Áudio PT-BR / JPN · Subs PT-BR · Dual · WEB DL","A")
    val b = source("Beta 4K","Audio original JPN · Legenda PT-BR","B")
    var batch by mutableStateOf(listOf(b,a))
    var episode by mutableStateOf("ep2")
    var selected = 0
    var reloads = 0
    var commits = 0
    var calls = 0
    var classCount = 0
    var composeNs = 0L
    var projectNs = 0L
    var disposed = 0
    var visible by mutableStateOf(true)
    var inputAt = -1L
    var drawMs = -1L
    val observer = object : SourceObserver {
        override fun input() {
            if (inputAt < 0) inputAt = SystemClock.elapsedRealtime()
        }
        override fun drawn(index: Int) {
            if (index == 0 && inputAt >= 0 && drawMs < 0) drawMs = SystemClock.elapsedRealtime()-inputAt
        }
        override fun projected(input: Int, classified: Int, nanos: Long) {
            calls++
            classCount = classified
            projectNs += nanos
        }
        override fun composed(nanos: Long) { commits++; composeNs += nanos }
        override fun disposed() { disposed++ }
    }
    val addon = mutableStateOf<String?>(null)
    var played: Stream? = null
    val choose: (Stream) -> Unit = { played = it; selected++ }
    val change: (String?) -> Unit = { addon.value = it }
    val reload: () -> Unit = { reloads++ }
    setContent {
        NuvioTheme {
            if (visible) CompositionLocalProvider(LocalSourceObserver provides observer, LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                val state = PlayerUiState(contentType="series",selectorProfile=profile,
                    sourceAllStreams=batch, sourceSelectedAddonFilter=addon.value,
                    currentStreamName=a.name,currentStreamAddonName=a.addonName,currentStreamUrl=a.url,
                    playingOrigin=a.addonSourceKey,episodeAllStreams=batch,episodeStreamsForVideoId=episode,
                    episodeSelectedAddonFilter=addon.value,showEpisodeStreams=true,currentVideoId="ep1")
                val streamFocus = remember { FocusRequester() }
                when (surface) {
                    SourceSurface.CURRENT -> StreamSourcesSidePanel(state,null,streamFocus,{},reload,change,{},
                        { change(null) },choose,modifier=Modifier.fillMaxHeight())
                    SourceSurface.EPISODE -> EpisodesSidePanel(state,remember { FocusRequester() },streamFocus,
                        {},{},reload,{},change,{},{},choose)
                    SourceSurface.INITIAL -> RightStreamSection(false,null,null,batch,emptyList(),emptyList(),addon.value,
                        ManualStreamSelection(),emptyList(),emptyList(),batch.size,{},{},{ change(null) },false,false,
                        StreamBadgePlacement.entries.first(),false,change,reload,null,null,{}, { stream,_ -> choose(stream) },
                        0,null,false,{},{},hazeState=null,modifier=Modifier.fillMaxWidth(0.6f).fillMaxHeight(),
                        browser=StreamScreenUiState(allStreams=batch,selectorProfile=profile,contentType="series",videoId="ep1"))
                }
            }
        }
    }
    fun node(tag: String) = onNodeWithTag("manual-$tag")
    fun focus(tag: String) {
        node(tag).performSemanticsAction(SemanticsActions.RequestFocus)
        node(tag).assertIsFocused()
    }
    fun press(tag: String, key: Key = Key.DirectionCenter) {
        focus(tag)
        node(tag).performKeyInput { pressKey(key) }
        waitForIdle()
    }
    fun capture(suffix: String) {
        if (!trial.startsWith("panel-selector")) return
        waitForIdle()
        SystemClock.sleep(180)
        val automation = inst.uiAutomation
        val image = checkNotNull(automation.takeScreenshot())
        val (out,input) = automation.executeShellCommandRw("dd of=/data/local/tmp/c21-${surface.name}-$suffix.png bs=65536")
        ParcelFileDescriptor.AutoCloseInputStream(out).use { result ->
            ParcelFileDescriptor.AutoCloseOutputStream(input).use {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))
            }
            result.readBytes()
        }
        image.recycle()
    }
    waitForIdle()
    val current = surface == SourceSurface.CURRENT
    val first = if (current) "card-1" else "card-0"
    val next = if (current) "card-0" else "card-1"
    node(first).assertIsFocused()
    node("ORDER").assertDoesNotExist()
    node("reorder").assertDoesNotExist()
    if (surface == SourceSurface.INITIAL) {
        // Compare the visible viewport to the actual second line, including nonlinear font scaling.
        val description = onNodeWithText("Beta 4K\nAudio original JPN · Legenda PT-BR", useUnmergedTree = true)
        val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        description.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val secondLineBottom = results.single().getLineBottom(1)
        val viewport = description.fetchSemanticsNode().boundsInRoot.height
        assertTrue("Two lines need $secondLineBottom px, visible $viewport px", viewport >= secondLineBottom - 1f)
        Log.i("C18Lab", "detailViewport=$viewport secondLineBottom=$secondLineBottom")
    }
    capture("top")
    val frames = java.util.concurrent.atomic.AtomicInteger()
    val slow = java.util.concurrent.atomic.AtomicInteger()
    val listener = android.view.Window.OnFrameMetricsAvailableListener { _, frame, _ ->
        frames.incrementAndGet()
        if (frame.getMetric(android.view.FrameMetrics.TOTAL_DURATION) > 16666667L) slow.incrementAndGet()
    }
    lateinit var window: android.view.Window
    runOnIdle {
        window = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
            .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).first().window
        window.addOnFrameMetricsAvailableListener(listener,android.os.Handler(android.os.Looper.getMainLooper()))
    }
    val projections = calls
    val start = SystemClock.elapsedRealtime()
    press(first, if (current) Key.DirectionUp else Key.DirectionDown)
    node(next).assertIsFocused()
    val duration = SystemClock.elapsedRealtime()-start
    assertEquals(projections,calls)
    press("AUDIO")
    node("option-0").assertIsFocused()
    node("option-0").performKeyInput { pressKey(Key.DirectionDown) }
    node("option-1").assertIsFocused()
    capture("menu")
    inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
    waitForIdle()
    node("AUDIO").assertIsFocused()
    press("QUALITY")
    press("option-2") // 2160p
    node("card-1").assertDoesNotExist()
    node("card-0").assertExists()
    capture("filtered")
    press("AUDIO")
    press("option-2") // pt-BR, with a zero count
    onNodeWithText(inst.targetContext.getString(R.string.stream_filter_empty)).assertExists()
    capture("zero")
    press("clear")
    // With tall cards the second item can be outside the composed viewport.
    node("card-0").assertExists()
    press("card-0", Key.DirectionDown)
    node("card-1").assertIsFocused()
    press("more")
    press("option-0")
    press("option-1")
    node("more").assertIsSelected()
    press("clear")
    // Keep a focused 1080p row while a much larger batch of higher-ranked releases arrives.
    press("more", Key.DirectionDown)
    node("card-1").assertIsFocused()
    runOnIdle { batch = listOf(a) }
    node("card-0").assertIsFocused()
    val initial = listOf(a) + List(10) { source("Original $it 720p","Audio ENG","F$it") }
    val later = List(5) { source("Later $it 4K","Audio PT-BR","L$it") }
    runOnIdle { batch = initial }
    node("card-0").assertIsFocused()
    runOnIdle { batch = later + initial }
    // Earlier origins insert immediately. The identical focused file is now sixth.
    node("reorder").assertDoesNotExist()
    node("card-5").assertIsFocused()
    press("card-5",Key.DirectionUp)
    node("card-4").assertIsFocused()
    press("card-4",Key.DirectionDown)
    node("card-5").assertIsFocused()
    runOnIdle { batch = listOf(a) }
    node("card-0").assertIsFocused()
    Log.i("C18Lab","batch=11+5 surface=$surface rtl=$rtl focusBefore=0 focusAfter=5 fifthNew=4")
    val more = List(136) { source("4K number $it","Audio POB","C$it") }
    runOnIdle { batch = more + a }
    node("reorder").assertDoesNotExist()
    node("card-136").assertIsFocused()
    capture("expanded")
    if (surface == SourceSurface.EPISODE) {
        press("strip",if (rtl) Key.DirectionLeft else Key.DirectionRight)
        node("origin-1").assertIsSelected()
        assertEquals("\u0000C",addon.value)
        press("QUALITY")
        press("option-2")
        press("clear")
        node("origin-1").assertIsSelected()
        runOnIdle { episode = "ep3"; batch = listOf(b); addon.value = null }
        node("card-0").assertIsFocused()
    }
    assertEquals(0,reloads)
    assertEquals(0,selected)
    val target = if (surface == SourceSurface.EPISODE) "card-0" else "card-136"
    node(target).performKeyInput { pressKey(Key.DirectionCenter); pressKey(Key.DirectionCenter) }
    runOnIdle {
        assertEquals(1, selected)
        assertEquals(if (surface == SourceSurface.EPISODE) b else a, played)
    }
    if (trial.startsWith("panel-selector")) {
        val sizes = listOf(10,2,2,30,5,18,15,12)
        val names = listOf("Sessão Fechada","Torrentio TB","Meteor","AniFrame","PJBR","Fenix Plus","BestCine","Veyra")
        val matrix = sizes.flatMapIndexed { i,n ->
            List(n) { j -> source("Test $j 1080p","Audio POB","$i-$j").copy(addonName=names[i]) }
        }
        focus("strip")
        runOnIdle { batch = matrix }
        waitForIdle()
        node("origin-0").assertIsSelected()
        node("card-0").assertIsDisplayed()
        node("strip").assertIsFocused()
        capture("all")
        for (strip in listOf(true,false)) {
            if (!strip) {
                for (next in listOf("AUDIO","more")) {
                    onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
                    node(next).assertIsFocused()
                }
                onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
                node("card-0").assertIsFocused()
            }
            for (forward in listOf(true,false)) {
                val direction = if (forward != rtl) Key.DirectionRight else Key.DirectionLeft
                val path = if (forward) (1..8) else (7 downTo 0)
                for (i in path) {
                    onNode(isFocused()).performKeyInput { pressKey(direction) }
                    waitForIdle()
                    node("origin-$i").assertIsSelected().assertIsDisplayed()
                    assertEquals(if (i == 0) null else "\u0000"+(i-1),addon.value)
                    if (strip) node("strip").assertIsFocused()
                    else onNode(isFocused()).assert(SemanticsMatcher("card after origin $i forward=$forward rtl=$rtl") {
                        it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)?.startsWith("manual-card-")==true
                    })
                    if (i==8 && strip) capture("distant")
                }
                onNode(isFocused()).performKeyInput { pressKey(direction) }
                node(if (forward) "origin-8" else "origin-0").assertIsSelected()
            }
        }
        assertEquals(0,reloads)
        assertEquals(1,selected)
    }
    runOnIdle { visible = false; window.removeOnFrameMetricsAvailableListener(listener) }
    waitForIdle()
    assertTrue(disposed>0)
    Log.i("C18Lab","selector=$surface rtl=$rtl keyToIdleMs=$duration keyToDrawMs=$drawMs commits=$commits composeNs=$composeNs " +
        "frames=$frames slow=$slow projects=$calls projectNs=$projectNs classified=$classCount disposed=$disposed pssKiB=${android.os.Debug.getPss()}")
}
