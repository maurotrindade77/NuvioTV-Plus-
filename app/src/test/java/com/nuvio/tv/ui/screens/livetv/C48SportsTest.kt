package com.nuvio.tv.ui.screens.livetv

import com.nuvio.tv.data.local.*
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.AddonResource
import java.io.ByteArrayOutputStream
import java.time.*
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class C48SportsTest {
    private val now = Instant.parse("2026-12-29T03:30:00Z").toEpochMilli()
    private fun feed(title: String = "Time A x Time B - Campeonato Inglês") = """
        <tv><channel id="one"><display-name>ESPN</display-name></channel>
        <channel id="two"><display-name>SporTV 2</display-name></channel>
        <programme channel="one" start="20261228233000 -0300" stop="20261229020000 -0300"><title>$title</title></programme>
        <programme channel="two" start="20261229023000 +0000" stop="20261229050000 +0000"><title>$title</title></programme></tv>
    """.trimIndent()
    private fun zip(text: String) = ByteArrayOutputStream().apply { GZIPOutputStream(this).use { it.write(text.toByteArray()) } }.toByteArray()
    private fun event(title: String) = readSports(zip(feed(title)).inputStream(),now).single()

    @Test fun oneMatchTwoStationsLocalDayAndPreciseNumbers() {
        val events = readSports(zip(feed()).inputStream(),now)
        val zone = ZoneId.of("America/Sao_Paulo")
        assertTrue(events.single().football)
        assertTrue(events.single().current(now))
        assertEquals(events, events.forDay(now,zone))
        assertTrue(events.forDay(now + 86400000L,zone).isEmpty())
        assertEquals(listOf("ESPN","SporTV 2"),events.single().channels)
        assertNotEquals(broadcasterKey("ESPN 2 HD"),broadcasterKey("ESPN HD"))
        assertNotEquals(broadcasterKey("Globo SP"),broadcasterKey("Globo RJ"))
        assertEquals(broadcasterKey("SporTV 2"),broadcasterKey("SPORTV2 FHD"))
    }
    @Test fun footballExcludesNflAndDistinguishesReplays() {
        assertFalse(event("A x B - Futebol Americano").football)
        assertTrue(event("VT - A x B").repeat)
        assertFalse(event("A x B - adiado").current(now))
        assertTrue(readSports(zip(feed("Programa de estúdio")).inputStream(),now).isEmpty())
    }
    @Test fun staleOrMaliciousGuideCannotSupplyEvents() {
        assertTrue(runCatching { readSports(zip(feed()).inputStream(),now+7200000L) }.isFailure)
        assertTrue(runCatching { readSports(zip("<!DOCTYPE tv SYSTEM 'file:///none'>"+feed()).inputStream(),now) }.isFailure)
        assertTrue(runCatching { LimitedFeed("01234".byteInputStream(),4).readBytes() }.isFailure)
    }
    @Test fun linksRequireInstalledAndCompatibleOrigin() {
        val provider = Addon("a","Sport",version="1",description=null,logo=null,baseUrl="https://example.invalid",
            catalogs=emptyList(),types=emptyList(),resources=listOf(AddonResource("stream",listOf("tv"),null)))
        val origin = liveOrigin(provider.baseUrl)
        val item = LiveChannel(origin,"tv","a","ESPN HD","Sport")
        val guide = TvGuide(1, origins=mapOf(origin to provider),lists=LiveTvLists(favorites=listOf(item),recent=listOf(item)))
        val fixture = event("A x B")
        assertEquals(listOf(item),fixture.links(guide.sportsChannels()))
        assertTrue(fixture.links(guide.copy(origins=emptyMap()).sportsChannels()).isEmpty())
        assertTrue(fixture.links(guide.copy(origins=mapOf(origin to provider.copy(enabled=false))).sportsChannels()).isEmpty())
        val more = guide.copy(visited=listOf(ChannelHit(item.copy(id="b"))))
        assertEquals(2,fixture.links(more.sportsChannels()).size)
    }
    @Test fun coalescesHttpAndRevalidatesThenHonorsRetryAfter() = runBlocking {
        MockWebServer().use { server ->
            val client = OkHttpClient.Builder().retryOnConnectionFailure(false).build()
            val request = Request.Builder().url(server.url("/guide")).build()
            val cache = ScheduleCache(SportsBudget()) {}
            server.enqueue(MockResponse().setBody(Buffer().write(zip(feed()))).setHeader("ETag","v1"))
            server.enqueue(MockResponse().setResponseCode(304))
            server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After","3600"))
            val results = (1..24).map { async(Dispatchers.IO) { cache.get(now,client,request) } }.awaitAll()
            assertTrue(results.all { it.events.size == 1 })
            assertEquals(1,server.requestCount)
            server.takeRequest()
            assertEquals(1,cache.get(now+10*MINUTE,client,request).events.size)
            assertEquals("v1",server.takeRequest().getHeader("If-None-Match"))
            val stale = cache.get(now+20*MINUTE,client,request)
            assertTrue(stale.unavailable)
            assertEquals(stale,cache.get(now+79*MINUTE,client,request))
            assertEquals(3,server.requestCount)
        }
    }
    @Test fun rollingLimitAndFailureBackoff() {
        val b = SportsBudget()
        repeat(6) { assertTrue(b.reserve(now+it*MINUTE*5)) }
        assertFalse(b.reserve(now+59*MINUTE))
        assertTrue(b.reserve(now+60*MINUTE))
        val errors = SportsBudget()
        var count = 0
        repeat(3600) {
            val time = now + it*1000
            if (errors.reserve(time)) { errors.failure(time,0); count++ }
        }
        assertEquals(4,count)
        assertEquals(60000L,retryDelay("Tue, 29 Dec 2026 03:31:00 GMT",now))
    }
}
