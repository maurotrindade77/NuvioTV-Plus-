package com.nuvio.tv.data.repository

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.local.PlaybackHttpModeState
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.Stream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class StreamSearchSessionCacheTest {

    @Test
    fun `a forced refresh takes over a pending search and both consumers get the new result`() = runTest {
        val cache = StreamSearchSessionCache(MutableStateFlow(PlaybackHttpModeState()))
        val key = mediaKey(searchMode = "", priorityBingeGroup = "")
        val finished = CompletableDeferred<Unit>()
        val loading = CompletableDeferred<Unit>()
        val old = async {
            cache.observe(key, forceRefresh = false) {
                flow {
                    try {
                        loading.complete(Unit)
                        awaitCancellation()
                    } finally { finished.complete(Unit) }
                }
            }.toList()
        }
        loading.await()
        val producers = AtomicInteger()
        val fresh = cache.observe(key, forceRefresh = true) { countedResult(producers, "Refreshed") }.toList()
        finished.await()
        assertEquals(fresh.last(), old.await().last())
        assertEquals(1, producers.get())
    }

    @Test
    fun `full search leaves an in-flight plugin continuation running`() = runTest {
        val cache = StreamSearchSessionCache(MutableStateFlow(PlaybackHttpModeState()))
        val pluginCancelled = AtomicBoolean(false)
        val pluginStarted = CompletableDeferred<Unit>()
        val releasePlugin = CompletableDeferred<Unit>()
        val key = StreamSearchRequestKey(
            profileId = 1,
            type = "series",
            videoId = "tt1",
            season = 1,
            episode = 5,
            sourceConfiguration = "config",
            searchMode = "continuePluginOnly"
        )

        val pluginJob = launch {
            cache.observe(key, forceRefresh = false) {
                flow {
                    emit(NetworkResult.Loading)
                    pluginStarted.complete(Unit)
                    try {
                        releasePlugin.await()
                        emit(NetworkResult.Success(emptyList()))
                    } catch (error: CancellationException) {
                        pluginCancelled.set(true)
                        throw error
                    }
                }
            }.collect { }
        }
        pluginStarted.await()

        cache.observe(key.copy(searchMode = ""), forceRefresh = false) {
            flow { emit(NetworkResult.Success(emptyList())) }
        }.toList()

        withContext(Dispatchers.IO) { delay(200) }
        assertFalse(pluginCancelled.get())
        releasePlugin.complete(Unit)
        pluginJob.cancel()
    }

    @Test
    fun `a different plugin priority starts its own search`() = runTest {
        val cache = StreamSearchSessionCache(MutableStateFlow(PlaybackHttpModeState()))
        val producers = AtomicInteger(0)
        val key = mediaKey(searchMode = "preferredPluginOnly", priorityBingeGroup = "local-plugin-a")

        cache.observe(key, forceRefresh = false, producer = { countedResult(producers, "A") })
            .first { it is NetworkResult.Success }
        cache.observe(
            key.copy(priorityBingeGroup = "local-plugin-b"),
            forceRefresh = false,
            producer = { countedResult(producers, "B") }
        ).first { it is NetworkResult.Success }

        assertEquals(2, producers.get())
    }

    @Test
    fun `peek finds a plugin continuation stored under another search mode`() = runTest {
        val cache = StreamSearchSessionCache(MutableStateFlow(PlaybackHttpModeState()))
        val key = mediaKey(searchMode = "continuePluginOnly", priorityBingeGroup = "local-plugin-a")

        cache.observe(key, forceRefresh = false) {
            flow { emit(NetworkResult.Success(listOf(AddonStreams("Example", null, emptyList())))) }
        }.toList()

        val peeked = cache.peek(mediaKey(searchMode = "", priorityBingeGroup = ""))
        assertEquals("Example", peeked?.single()?.addonName)
        assertNull(
            cache.peek(
                mediaKey(searchMode = "", priorityBingeGroup = "")
                    .copy(sourceConfiguration = "updated-config")
            )
        )
    }

    @Test
    fun `peek keeps the requested plugin when another priority is cached`() = runTest {
        val cache = StreamSearchSessionCache(MutableStateFlow(PlaybackHttpModeState()))
        cache.observe(mediaKey(searchMode = "continuePluginOnly", priorityBingeGroup = "local-plugin-a"), forceRefresh = false) {
            flow { emit(NetworkResult.Success(listOf(AddonStreams("A", null, emptyList())))) }
        }.toList()
        cache.observe(mediaKey(searchMode = "continuePluginOnly", priorityBingeGroup = "local-plugin-b"), forceRefresh = false) {
            flow { emit(NetworkResult.Success(listOf(AddonStreams("B", null, emptyList())))) }
        }.toList()

        assertNull(cache.peek(mediaKey(searchMode = "", priorityBingeGroup = "")))
        assertEquals(
            "A",
            cache.peek(mediaKey(searchMode = "", priorityBingeGroup = "local-plugin-a"))?.single()?.addonName
        )
    }

    @Test
    fun `a second subscriber keeps the producer alive until it also leaves`() = runTest {
        val cache = StreamSearchSessionCache(MutableStateFlow(PlaybackHttpModeState()), scope = backgroundScope)
        val key = mediaKey("", "")
        val began = CompletableDeferred<Unit>()
        val closed = CompletableDeferred<Unit>()
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            cache.observe(key, false) {
                flow {
                    try {
                        began.complete(Unit)
                        awaitCancellation()
                    } finally { closed.complete(Unit) }
                }
            }.toList()
        }
        began.await()
        val second = launch(start = CoroutineStart.UNDISPATCHED) {
            cache.observe(key, false) { error("shared search started twice") }.toList()
        }
        first.cancelAndJoin()
        assertFalse(closed.isCompleted)
        second.cancelAndJoin()
        closed.await()
    }

    @Test
    fun `renewal preserves other results without extending their original lifetime`() = runTest {
        var now = 100L
        val cache = StreamSearchSessionCache(MutableStateFlow(PlaybackHttpModeState()), scope = backgroundScope,
            nowMs = { now }, completedTtlMs = 50)
        val key = mediaKey("", "")
        val a = source("one", "a")
        val b = source("one", "b")
        val other = source("two", "other")
        cache.observe(key, false) { flow { emit(NetworkResult.Success(listOf(a, other))) } }.toList()
        now = 130
        val old = cache.rejectLink(key, "one", a.streams.single().url!!)
        assertEquals(listOf(other), cache.peek(key))
        val latest = cache.rejectLink(key, "one", a.streams.single().url!!)
        cache.publishRenewedAddon(latest, b)
        cache.publishRenewedAddon(old, a)
        assertEquals(listOf(b, other), cache.peek(key))
        now = 150
        assertNull(cache.peek(key))
    }

    private fun source(addon: String, file: String) = AddonStreams(addon, null, listOf(Stream(
        name = file, title = null, description = null, url = "https://fixture.invalid/$file", ytId = null,
        infoHash = null, fileIdx = null, externalUrl = null, behaviorHints = null, addonName = addon,
        addonLogo = null, addonSourceKey = addon,
    )))

    private fun mediaKey(searchMode: String, priorityBingeGroup: String) = StreamSearchRequestKey(
        profileId = 1,
        type = "series",
        videoId = "tt1",
        season = 1,
        episode = 6,
        sourceConfiguration = "config",
        searchMode = searchMode,
        priorityBingeGroup = priorityBingeGroup
    )

    private fun countedResult(producers: AtomicInteger, name: String) = flow {
        producers.incrementAndGet()
        emit(NetworkResult.Success(listOf(AddonStreams(name, null, emptyList()))))
    }
}
