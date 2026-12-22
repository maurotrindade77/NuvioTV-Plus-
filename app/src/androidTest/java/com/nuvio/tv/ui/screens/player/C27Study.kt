@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.nuvio.tv.ui.screens.player

import android.graphics.Color
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.atomic.AtomicInteger

/** Synthetic provider controls, never compiled into the TV application. */
internal class C27Study(private val case: String) {
    val hole = case.startsWith("hole-")
    val signalled = case=="hole-return" || case=="hole-exhausted"
    val countForSignal get()=count.get()
    val edge = case.startsWith("ab-edge-")
    val screen = case.startsWith("ab-delayed-trim-")
    val extended = edge && case.contains("-rich")
    val paced = screen && case.contains("-paced")
    val paceMs = if (case.endsWith("-timeout")) 1750L else 700L
    @Volatile var switchContentMs: Long? = null
    @Volatile private var blocked = -1
    private val count = AtomicInteger()

    // Keep a single publication missing across prepares. A returning copy always
    // contains the original transport bytes, including its audio and timestamps.
    @Synchronized fun miss(clip: Int, armed: Boolean, time: Long): Boolean {
        if (blocked < 0 && armed) blocked = clip
        if (clip != blocked) return false
        val request = count.incrementAndGet()
        val fail = when (case) {
            "hole-third" -> request < 3
            "hole-fifth" -> request < 5
            "hole-fourth", "hole-falsegap", "hole-return" -> request < 4
            else -> true
        }
        log("holeAt=$time clip=$clip ordinal=$request fail=$fail")
        return fail
    }

    fun gap(clip: Int, time: Long): Boolean {
        if (case != "hole-gap" && case != "hole-falsegap") return false
        if (clip != blocked || count.get() < 3) return false
        log("gapAt=$time clip=$clip count=${count.get()}")
        return true
    }

    // This is an oracle from the generator, NOT metadata the app can assume exists.
    fun start(first: Int, time: Long): String {
        val absolute = switchContentMs ?: return ""
        if (!case.endsWith("-hint")) return ""
        val target = absolute - first*3003L
        val suggested = target - if (case.contains("-wrong-")) 15015L else 0L
        log("hintAt=$time first=$first target=$target suggested=$suggested")
        if (suggested !in 0L until 150150L) return ""
        return "#EXT-X-START:TIME-OFFSET=${suggested/1000}.${(suggested%1000).toString().padStart(3,'0')},PRECISE=YES\n"
    }

    // Read only a numeric synthetic marker on the disposable test display. Never
    // save a screenshot or transfer pixels. Screen sampling runs off the UI thread.
    fun display(server: SportServer) {
        val t = server.age
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val end = server.age
        if (bitmap == null) {
            log("screenAt=$t end=$end frame=-2")
            return
        }
        try {
            fun bright(x: Int): Boolean {
                val color = bitmap.getPixel(x*bitmap.width/240, 98*bitmap.height/135)
                return Color.green(color)>160
            }
            var frame = -1
            if (bright(34) && !bright(24)) {
                frame=0
                for (i in 0 until 18) if (bright(44+10*i)) frame+=1 shl i
            }
            log("screenAt=$t end=$end frame=$frame width=${bitmap.width} height=${bitmap.height}")
        } finally { bitmap.recycle() }
    }

    companion object {
        fun cases(trial: String): List<String>? = when (trial) {
            "repair-H-full","repair-K-full" -> listOf(
                "ab-delayed-trim-plain","ab-delayed-trim-paced","ab-delayed-trim-paced-timeout",
                "ab-delayed-trim-paced-hint","ab-delayed-trim-paced","ab-delayed-trim-plain",
                "ab-delayed-trim-paced-timeout","ab-delayed-trim-paced","ab-shared","ab-delayed-full",
                "joint-healthy","ab-explicit")
            "repair-J-full","repair-L-full" -> listOf(
                "hole-return","movie:fourth","series:fourth","hole-exhausted","hole-third","hole-fourth")
            "repair-U-full","repair-R-full","repair-T-full" -> listOf(
                "ab-delayed-trim-plain","ab-delayed-trim-paced","ab-delayed-trim-paced-timeout",
                "ab-delayed-trim-paced-hint","ab-delayed-trim-paced","ab-delayed-trim-plain")
            "repair-G-full" -> listOf("hole-absent","hole-third","hole-fourth","hole-gap","hole-falsegap")
            "repair-P-full" -> listOf("joint-healthy","ab-edge-hint","ab-edge-rich","ab-edge-rich-hint",
                "ab-edge-rich-wrong-hint","ab-edge-skew-hint","ab-shared")
            "repair-V-full", "repair-W-full" -> listOf("ab-delayed-trim-plain","ab-delayed-trim-hint",
                "ab-delayed-trim-paced","ab-delayed-trim-paced-hint","ab-delayed-trim-plain","ab-delayed-trim-paced")
            else -> null
        }
        private fun log(message: String) { Log.i("C21Clock",message) }
    }
}
