@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.nuvio.tv.ui.screens.player

import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
import com.nuvio.tv.ui.navigation.Screen
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.R
import com.nuvio.tv.data.local.*
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.ui.screens.livetv.*
import com.nuvio.tv.ui.screens.settings.LivePlaybackTraceDialog
import com.nuvio.tv.ui.screens.settings.PlaybackAttemptTraceDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LiveTvRemoteTest {
    @get:Rule val compose = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext.createConfigurationContext(
        android.content.res.Configuration(instrumentation.targetContext.resources.configuration).apply {
            setLocale(java.util.Locale.forLanguageTag("pt-BR"))
        }
    )

    @Composable
    private fun PortugueseFixture(content: @Composable () -> Unit) {
        CompositionLocalProvider(androidx.compose.ui.platform.LocalResources provides context.resources) {
            NuvioTheme { content() }
        }
    }

    @Test fun favoritesAndFilteredRecentKeepSeparateOriginsUntilConfirmation() {
        val providers = listOf("BestCine", "Fênixtv").map {
            Addon(it, it, version = "1", description = null, logo = null, baseUrl = "https://fixture.invalid/$it",
                catalogs = emptyList(), types = emptyList(), resources = emptyList())
        }.associateBy { liveOrigin(it.baseUrl) }
        var lists = LiveTvLists()
        for ((origin, addon) in providers) {
            listOf("SporTV", "Cinema", "Notícias", "Natureza", "Música", "Cultura").forEachIndexed { index, title ->
                val channel = LiveChannel(origin, "channel", "id-$index", title, addon.name, index + 1L)
                lists = lists.watched(channel)
                if (index < 3) lists = lists.toggle(channel)
            }
        }
        var selected: LiveChannel? = null
        var displayed by mutableStateOf(lists)
        compose.setContent {
            PortugueseFixture {
                LiveTvContent(TvGuide(1, origins = providers, lists = displayed, loading = false),
                    { _, _ -> error("unexpected catalog") }, { error("unexpected request") }, { displayed = displayed.toggle(it) }) { item, _ -> selected = item }
            }
        }
        val data = instrumentation.context.assets.open("c17-low.ts").use { it.readBytes() }
        val background = compose.runOnIdle {
            val source = androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory {
                androidx.media3.datasource.ByteArrayDataSource(data)
            }.createMediaSource(androidx.media3.common.MediaItem.fromUri("memory:///channel.ts"))
            androidx.media3.exoplayer.ExoPlayer.Builder(instrumentation.targetContext).build().apply {
                repeatMode = androidx.media3.common.Player.REPEAT_MODE_ONE
                setMediaSource(source)
                prepare()
                play()
            }
        }
        try {
            val playing = java.util.concurrent.atomic.AtomicBoolean()
            compose.runOnIdle {
                playing.set(background.isPlaying)
                background.addListener(object : androidx.media3.common.Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) { playing.set(isPlaying) }
                })
            }
            compose.waitUntil(15000) { playing.get() }
            press(R.string.live_favorites)
            compose.onAllNodesWithText("SporTV").assertCountEquals(2)
            compose.onAllNodesWithText("SporTV")[0].performSemanticsAction(SemanticsActions.RequestFocus)
            capture("favorites")
            compose.onNode(isFocused()).performSemanticsAction(SemanticsActions.OnLongClick)
            compose.waitForIdle()
            compose.onAllNodesWithText("SporTV").assertCountEquals(1)
            compose.onNode(isFocused()).assertIsDisplayed()
            press(R.string.live_recent)
            press(R.string.live_all_providers)
            compose.onNode(hasText("BestCine") and hasAnyAncestor(isPopup()))
                .performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
            compose.onAllNodesWithText("Fênixtv").assertCountEquals(0)
            compose.onNodeWithText("Natureza").performSemanticsAction(SemanticsActions.RequestFocus)
            capture("recent")
            assertNull(selected)
            assertEquals(lists.recent, displayed.recent)
            compose.runOnIdle { assertTrue(background.isPlaying) }
            compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
            compose.waitForIdle()
            assertEquals("BestCine", selected?.addon)
            assertEquals("id-3", selected?.id)
        } finally { compose.runOnIdle { background.release() } }
    }

    @Test fun bothReadersKeepDenseEventsAndShareTheTechnicalStyle() {
        val id = "c15a9540"
        val profile = 7081
        val point = TraceLivePoint(59954, 168, 2100, TraceHlsPlaylist(1, 32048, 7, 30))
        val attempt = recentPlaybackAttempts.open(profile, AttemptEngine.MEDIA3, AttemptDns.CLOUDFLARE, id)
        repeat(12) {
            attempt.playerFault(SystemClock.elapsedRealtime(), 2000, java.net.SocketTimeoutException(), point)
        }
        attempt.close()
        val saved = SavedLivePlaybackSession(id, null, 1, 60000, true, 1, 1, buildString {
            appendLine("live-session elapsedMs=60000 closed=true attempts=1")
            repeat(11) { appendLine("t+${it * 5000}ms #1 sample ${point.describe()}") }
            append("t+60000ms #1 player-error code=2000 cause=timeout resource=manifest http=unknown load=13 ${point.describe()}")
        })
        var live by mutableStateOf(true)
        var reducedHeight by mutableStateOf(false)
        compose.setContent {
            PortugueseFixture {
                val config = android.content.res.Configuration(androidx.compose.ui.platform.LocalConfiguration.current)
                if (reducedHeight) config.screenHeightDp = 400
                CompositionLocalProvider(androidx.compose.ui.platform.LocalConfiguration provides config) {
                    if (live) LivePlaybackTraceDialog(listOf(saved, saved.copy(id = "previous"))) {}
                    else PlaybackAttemptTraceDialog(profile) {}
                }
            }
        }
        val sizes = listOf(R.string.trace_compact, R.string.trace_normal, R.string.trace_large)
        val closed = context.getString(R.string.attempt_event_closed)
        press(R.string.trace_help)
        compose.onNodeWithText(context.getString(R.string.live_trace_signal_help), substring = true).assertExists()
        compose.onNodeWithText("Os tempos de DNS", substring = true).assertExists()
        press(R.string.trace_back)
        for (size in sizes) {
            press(R.string.trace_text)
            press(size)
            compose.onNodeWithText(id, substring = true).assertExists()
            reachLastPage("windowMs=unknown")
        }
        press(R.string.trace_text)
        press(R.string.trace_technical)
        for (size in sizes) {
            press(R.string.trace_text)
            press(size)
            reachLastPage("windowMs=unknown")
        }
        repeat(14) { press(R.string.trace_next) }
        compose.onNodeWithText("segments=30", substring = true).assertExists()
        compose.onNodeWithText("code=2000", substring = true).assertExists()
        capture("live")
        compose.runOnIdle { reducedHeight = true }
        repeat(6) { press(R.string.trace_next) }
        compose.onNodeWithText("segments=30", substring = true).assertIsDisplayed()
        compose.onNodeWithText(id, substring = true).assertIsDisplayed()
        compose.runOnIdle { reducedHeight = false }
        press(R.string.live_trace_next_session)
        compose.onNodeWithText("previous", substring = true).assertExists()
        compose.runOnIdle { live = false }
        press(R.string.trace_text)
        compose.onNodeWithText("✓ " + context.getString(R.string.trace_technical)).assertExists()
        press(R.string.trace_large)
        for (page in 1..5) {
            press(R.string.trace_next)
            if (compose.onAllNodesWithText("aheadMs=168", substring = true).fetchSemanticsNodes().isNotEmpty()) break
        }
        compose.onNodeWithText("aheadMs=168", substring = true).assertExists()
        capture("attempt")
        for (size in sizes) {
            press(R.string.trace_text)
            press(size)
            compose.onNodeWithText(id, substring = true).assertExists()
            reachLastPage(closed)
        }
        press(R.string.trace_text)
        press(R.string.trace_reading)
        for (size in sizes) {
            press(R.string.trace_text)
            press(size)
            reachLastPage(closed)
        }
        press(R.string.trace_text)
        press(R.string.trace_normal)
    }

    @Test fun localizedSidebarFocusAndDestination() {
        val english = instrumentation.targetContext.createConfigurationContext(
            android.content.res.Configuration(context.resources.configuration).apply { setLocale(java.util.Locale.US) }
        )
        assertEquals("TV ao vivo", context.getString(R.string.nav_live_tv))
        assertEquals("Tv Ao Vivo", context.getString(R.string.sidebar_live_tv))
        assertEquals("Live TV", english.getString(R.string.sidebar_live_tv))
        var open by mutableStateOf(true)
        var route by mutableStateOf(Screen.Search.route)
        compose.setContent {
            PortugueseFixture {
                val items = com.nuvio.tv.localizedSidebarItems(com.nuvio.tv.domain.model.DiscoverLocation.IN_SIDEBAR)
                val index = items.indexOfFirst { it.route == Screen.LiveTv.route }
                check(items[index-1].route == Screen.Search.route && items[index+1].route == Screen.Library.route)
                val focus = remember { items.associate { it.route to androidx.compose.ui.focus.FocusRequester() } }
                val selected = items.single { it.route == route }
                androidx.activity.compose.BackHandler(enabled = !open) { open = true }
                if (open) {
                    androidx.compose.foundation.layout.Box(
                        androidx.compose.ui.Modifier.width(com.nuvio.tv.ui.theme.NuvioComponents.tokens.sidebar.expandedWidth)
                    ) {
                        com.nuvio.tv.ModernSidebarBlurPanel(items, route, true, 1f, 1f, 1f, false,
                            remember { dev.chrisbanes.haze.HazeState() },
                            androidx.compose.foundation.shape.RoundedCornerShape(0.dp),
                            focus, {}, { route = it; open = false }, "TCL", "#000000", null, false, {})
                    }
                    LaunchedEffect(Unit) { focus.getValue(route).requestFocus() }
                } else {
                    com.nuvio.tv.CollapsedSidebarPill(selected.label, selected.iconRes, selected.icon, true, false) {
                        open = true
                    }
                }
            }
        }
        fun key(k: Key) {
            compose.onNode(isFocused()).performKeyInput { pressKey(k) }
            compose.waitForIdle()
        }
        compose.waitForIdle()
        key(Key.DirectionDown)
        compose.onNodeWithText("Tv Ao Vivo").assertIsDisplayed()
        compose.onNodeWithContentDescription("Tv Ao Vivo").assertIsDisplayed()
        capture("menu")
        key(Key.DirectionDown)
        key(Key.DirectionUp)
        key(Key.DirectionCenter)
        compose.runOnIdle { assertEquals(Screen.LiveTv.route, route); assertFalse(open) }
        compose.onNodeWithContentDescription("Tv Ao Vivo").assertExists()
        capture("collapsed")
        instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
        compose.onNodeWithText("Tv Ao Vivo").assertIsDisplayed()
    }

    @Test fun bothReadersShowTheSameCompletedLookupAndFirstFailure() {
        val profile = 81993
        val session = "c1800001"
        val trace = LivePlaybackTrace()
        val record = recentPlaybackAttempts.open(profile,AttemptEngine.MEDIA3,AttemptDns.CLOUDFLARE,session)
        val t = record.snapshot(SystemClock.elapsedRealtime()).startedAtElapsedMs
        val query = CallDnsTiming(record.dnsEvidence,AttemptDns.CLOUDFLARE)
        query.start("fixture",t+100)
        query.end("fixture",t+122,true)
        trace.beginAttempt(t+300,1,session,record.id,record.dnsEvidence)
        trace.firstFrame(t+400)
        record.loadFault(t+3492000,TraceResource.SEGMENT,23,com.nuvio.tv.core.network.CloudflareDns.Unavailable())
        val saved = checkNotNull(trace.finishSession(t+3500000))
        record.close()
        assertEquals(saved.dns.single(),record.snapshot(t+3500001).dnsSummary)
        var live by mutableStateOf(true)
        val prefs=instrumentation.targetContext.getSharedPreferences("trace_reading",0)
        val previous=prefs.getBoolean("mono",false)
        val size=prefs.getInt("size",1)
        prefs.edit().putBoolean("mono",true).putInt("size",2).commit()
        try {
            compose.setContent {
                PortugueseFixture {
                    if (live) LivePlaybackTraceDialog(listOf(saved)) {}
                    else PlaybackAttemptTraceDialog(profile) {}
                }
            }
            for (reader in listOf("dns-live","dns-attempt")) {
                compose.waitForIdle()
                for (label in listOf("Tentativa 1 · DNS Cloudflare", "1ª resolução em 22 ms",
                    "1ª falha DNS aos 58 min 12 s","Segmento · Resolução indisponível")) {
                    compose.onNodeWithText(label,substring = true).assertIsDisplayed()
                }
                capture(reader)
                compose.runOnIdle { live = false }
            }
        } finally {
            prefs.edit().putBoolean("mono",previous).putInt("size",size).commit()
        }
    }


    private fun reachLastPage(marker: String) {
        val last = SemanticsMatcher("last page") { node ->
            if (!node.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Text)) return@SemanticsMatcher false
            node.config[androidx.compose.ui.semantics.SemanticsProperties.Text]
                .any { label ->
                    val fields = label.text.split('/')
                    fields.size == 2 && fields[0].toIntOrNull() != null && fields[0] == fields[1]
                }
        }
        for (page in 1..40) {
            if (compose.onAllNodes(last).fetchSemanticsNodes().isNotEmpty()) break
            press(R.string.trace_next)
        }
        compose.onNode(last).assertIsDisplayed()
        compose.onNodeWithText(marker, substring = true).assertIsDisplayed()
    }

    private fun press(label: Int) {
        compose.onNodeWithText(context.getString(label)).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        val automation = instrumentation.uiAutomation
        val bitmap = checkNotNull(automation.takeScreenshot())
        val (out, input) = automation.executeShellCommandRw("dd of=/data/local/tmp/c15-$name.png bs=65536")
        ParcelFileDescriptor.AutoCloseInputStream(out).use { output ->
            ParcelFileDescriptor.AutoCloseOutputStream(input).use { stream ->
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
            }
            output.readBytes()
        }
        bitmap.recycle()
    }
}
