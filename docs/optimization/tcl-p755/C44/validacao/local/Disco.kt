package com.nuvio.tv.ui.screens.player

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.InternalPlayerEngine
import com.nuvio.tv.data.local.ProfileDataStoreFactory
import com.nuvio.tv.data.local.WatchProgressPreferences
import com.nuvio.tv.domain.model.WatchProgress
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import java.io.File
import java.nio.file.Files

// Simulated player and repository routing. Real controller timing, progress model,
// local preference storage and disk reads. No connection to a device or remote account.
private class Disk(root: File) {
    val job = SupervisorJob()
    private val ioScope = CoroutineScope(job + Dispatchers.IO)
    private val stores = mutableMapOf<Pair<Int,String>, DataStore<Preferences>>()
    private val factory = mockk<ProfileDataStoreFactory>()
    private val manager = mockk<ProfileManager>()
    val data: WatchProgressPreferences
    init {
        every { manager.activeProfileId } returns MutableStateFlow(1)
        every { factory.get(any(),any()) } answers {
            val key = firstArg<Int>() to secondArg<String>()
            synchronized(stores) {
                stores.getOrPut(key) {
                    PreferenceDataStoreFactory.create(scope = ioScope) {
                        File(root, "${key.first}-${key.second}.preferences_pb")
                    }
                }
            }
        }
        data = WatchProgressPreferences(factory,manager)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
fun main() = runTest {
    val dir = Files.createTempDirectory("c44-disposable").toFile()
    val ext = "com.nuvio.tv.ui.screens.player.PlayerRuntimeControllerPlaybackEventsKt"
    mockkStatic(ext)
    var disk = Disk(dir)
    try {
        val c = mockk<PlayerRuntimeController>(relaxed = true)
        val p = mockk<ExoPlayer>(relaxed = true)
        val seek = VodSeekObservation { testScheduler.currentTime }
        val repo = c.watchProgressRepository
        var timer: Job? = null
        var current = 152_288L
        var episode = 0
        var rendered = true
        every { c.scope } returns this@runTest
        every { c.seekProgressSyncJob } answers { timer }
        every { c.seekProgressSyncJob = any() } answers { timer = firstArg<Job?>() }
        every { c.seekProgressSyncDebounceMs } returns 700L
        every { c._exoPlayer } returns p
        every { c.vodSeek } returns seek
        every { c._playbackTimeline } returns MutableStateFlow(PlaybackTimelineState())
        every { c.currentInternalPlayerEngine } returns InternalPlayerEngine.EXOPLAYER
        every { c.lastAddonPlayerAction } returns null
        every { c.discFeatureTitle } returns null
        every { c.contentId } returns "fixture"
        every { c.contentType } returns "series"
        every { c.profileId } returns 1
        every { c.currentSeason } returns 4
        every { c.currentEpisode } answers { episode }
        every { c.currentVideoId } answers { "fixture:4:$episode" }
        every { c.hasRenderedFirstFrame } answers { rendered }
        every { p.duration } returns 900_000L
        every { p.currentPosition } answers { current }
        every { c.emitSeekScrobbleRestart(any()) } just Runs
        every { c.logScrobbleDiagnostic(any(), any()) } just Runs
        every { c.emitStopScrobbleForCurrentProgress() } just Runs
        coEvery { repo.normalizeParentContentId(any(),any(),any()) } answers { firstArg<String>() }
        coEvery { repo.saveProgress(any(),any<Int>(),any()) } coAnswers {
            val progress = firstArg<WatchProgress>()
            val profile = secondArg<Int>()
            runBlocking { disk.data.saveProgress(progress,profile) }
        }
        for (mode in listOf("pending","ready","playing","paused","held","heldAfterReady")) {
            for (delay in listOf(699L,700L,701L)) {
                episode++
                val id = episode
                rendered = true
                seek.request(p,152_288L,true,142_138L,SeekSync.PREVIOUS)
                current = 142_138L
                c.scheduleProgressSyncAfterSeek()
                advanceTimeBy(400)
                if (mode != "pending") {
                    if (mode == "held") current=180_255L
                    seek.observe(p,current,true,mode == "paused")
                    if (mode == "playing" || mode == "heldAfterReady") {
                        current = if (mode == "playing") 142_438L else 180_255L
                        seek.observe(p,current,true,false)
                    }
                }
                advanceTimeBy(delay-400)
                runCurrent()
                c.flushPlaybackSnapshotForSwitchOrExit()
                seek.clear()
                episode++
                rendered = false
                current=0
                runCurrent()
                advanceTimeBy(701)
                runCurrent()
                val expected = when(mode) {
                    "held", "pending" -> 152_288L
                    "playing" -> 142_438L
                    else -> 142_138L
                }
                runBlocking {
                    disk.job.cancelAndJoin()
                    disk = Disk(dir)
                    withTimeout(8000) {
                        val item = disk.data.getEpisodeProgress("fixture",4,id,1).first()
                        check(item?.position == expected) { "$mode delay=$delay item=$item expected=$expected" }
                        check(disk.data.getEpisodeProgress("fixture",4,id+1,1).first() == null)
                        check(disk.data.getEpisodeProgress("fixture",4,id,2).first() == null)
                        println("$mode exitMs=$delay episode=$id positionMs=$expected next=empty otherProfile=empty")
                    }
                }
            }
        }
    } finally {
        runBlocking { disk.job.cancelAndJoin() }
        unmockkStatic(ext)
        dir.deleteRecursively()
    }
}
