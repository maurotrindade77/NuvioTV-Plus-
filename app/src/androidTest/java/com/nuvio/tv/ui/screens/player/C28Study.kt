package com.nuvio.tv.ui.screens.player

import android.util.Log

/**
 * Synthetic publisher only. No behavior in the app under test is overridden.
 * A generator that knows the scene can wait for a real playlist update before
 * returning EXT-X-START. This isolates timing from the separate matching study.
 */
internal class C28Study(private val case: String) {
    val lateWindow = case == "hole-next" || case == "hole-still"

    @Volatile var thirdError = -1L
    val repair = case.startsWith("hole-replace")
    val independent = case.startsWith("hole-flag")
    val fastFailure = case == "hole-early" || case == "hole-flag-fast"
    private val copy = case == "hole-backup" || fastFailure || case == "hole-flag"
    val alternate = copy || case == "hole-unavailable" || case == "hole-flag-both"
    private var blocked = -1
    private var primary = -1
    private var window = -1
    @Volatile private var replacement = -1
    private var waited = false

    @Synchronized fun remember(clip: Int, route: Int, first: Int) {
        if (blocked < 0) {
            blocked = clip
            primary = route
            window = first
        }
    }
    @Synchronized fun canServe(clip: Int, route: Int, current: Int): Boolean =
        clip == blocked && (case == "hole-next" && current > window ||
            copy && route != primary ||
            repair && route == 3 && case != "hole-replace-absent")

    @Synchronized fun route(clip: Int, first: Int, normal: Int, ordinal: Int, time: Long): Int {
        if (!repair || clip != blocked || first <= window || ordinal < 2) return normal
        if (replacement < 0) {
            replacement = clip
            Log.i("C21Clock", "sportReplace=$time clip=$clip first=$first ordinal=$ordinal")
        }
        return 3
    }

    // Block at most the initial playlist reply in the test server. The B clock
    // advances normally, by one 15.015 s block per real publication.
    @Synchronized fun publish(server: SportServer, scene: Long?): Boolean {
        if (!case.startsWith("ab-edge-roll") || scene == null) return true
        if (waited) return validated
        waited = true
        val start = server.age
        val initial = server.origin(true)
        fun tail() = (server.origin(true)+50)*3003L-scene
        val budget = if (case.contains("short")) 1200L else 9800L
        while (tail() < 16515L && server.age-start < budget) Thread.sleep(30L)
        validated = tail() in 16515L..150150L
        Log.i("C21Clock","sportRoll=${server.age} first=$initial new=${server.origin(true)} tail=${tail()} elapsed=${server.age-start} usable=$validated")
        return validated
    }
    private var validated = false

    companion object {
        fun cases(trial: String): List<String>? = when (trial) {
            "repair-I-full" -> listOf("hole-backup","hole-flag","hole-early","hole-flag-fast","hole-flag-both")
            "repair-O-full" -> listOf("hole-flag-both","hole-flag-fast","hole-early","hole-flag","hole-backup")
            "repair-Q-full","repair-S-full","repair-Y-full" -> listOf(
                "hole-next","hole-still","hole-next","hole-next:hold")
            "repair-D-full" -> listOf("joint-healthy","ab-edge-single","ab-edge-hint","ab-edge-roll-hint",
                "ab-edge-roll-wrong-hint","ab-edge-roll-short-hint","ab-edge-roll-alt-hint","ab-shared")
            "repair-E-full" -> listOf("ab-edge-single","joint-healthy","ab-edge-roll-hint","ab-edge-hint",
                "ab-edge-roll-alt-hint","ab-edge-roll","ab-edge-rich-hint","ab-edge-skew-hint")
            "repair-F-full" -> listOf("hole-absent","hole-backup","hole-unavailable","hole-fourth")
            "repair-N-full" -> listOf("hole-replace","hole-replace-absent","hole-return","hole-exhausted")
            else -> null
        }
    }
}
