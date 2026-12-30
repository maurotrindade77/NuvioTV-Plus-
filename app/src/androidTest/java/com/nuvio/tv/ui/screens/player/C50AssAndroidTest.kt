@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.tv.ui.screens.player

import androidx.media3.common.MediaItem
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.domain.model.Subtitle
import com.nuvio.tv.libass.media.AssHandler
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class C50AssAndroidTest {
    @Test fun externalTrackCanBeReplacedAndRetiredWithoutReplacingTheItem() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val ass = """
            [Script Info]
            ScriptType: v4.00+
            PlayResX: 640
            PlayResY: 360
            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,,Teste
        """.trimIndent() + "\n"
        instrumentation.runOnMainSync {
            val player = ExoPlayer.Builder(instrumentation.targetContext).build()
            val handler = AssHandler()
            try {
                handler.init(player)
                // No prepare or I/O. Use the native renderer with a pending 10-minute seek.
                player.setMediaItem(MediaItem.fromUri("asset:///c50.mp4"), 600000L)
                val item = player.currentMediaItem
                val position = player.currentPosition
                val sub = Subtitle("fixture", "asset:///c50.ass", "pt", "fixture", null)
                val choice = ExternalAssSelection(player, handler, sub)
                runBlocking {
                    check(choice.install(ass))
                    handler.onTracksChanged(externalAssTracks)
                    val first = checkNotNull(handler.track)
                    check(choice.install(ass.replace("Teste","Segundo")))
                    handler.onTracksChanged(externalAssTracks)
                    val second = checkNotNull(handler.track)
                    check(first !== second)
                    choice.retired = true
                    check(!choice.install(ass))
                    check(second === handler.track)
                    handler.onTracksChanged(Tracks.EMPTY)
                    check(handler.track == null)
                }
                check(item != null && player.currentMediaItem == item && player.currentPosition == position)
            } finally {
                player.release()
                handler.release()
            }
        }
    }
}
