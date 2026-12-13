package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.network.*
import com.nuvio.tv.data.local.LivePlaybackSessions
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import java.net.*
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.json.Json
import javax.net.ssl.SSLException
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule

class C18PlaybackDnsTest {
    @get:Rule val clock = DnsElapsedClockRule()
    private val cf = AttemptDns.CLOUDFLARE
    private val state = PlaybackDnsEvidence(0,cf)
    private fun timing() = CallDnsTiming(state, cf)

    @Test fun zeroIsMeasuredOnlyWhenPaired() {
        val a = timing()
        assertNull(state.snapshot().durationMs)
        a.end("a",478,true)
        assertFalse(state.snapshot().started)
        a.start("a",479)
        assertNull(state.snapshot().durationMs)
        assertTrue(state.snapshot().started)
        a.end("a",479,true)
        assertEquals(0L,state.snapshot().durationMs)
        assertEquals(479L,state.snapshot().completedAtMs)
        a.end("a",510,true)
        assertEquals(0L,state.snapshot().durationMs)
    }

    @Test fun orphanInvertedOverlapMismatchAndRedirect() {
        val a = timing()
        a.end("a",7,true)
        a.start("a",10); a.end("a",9,true)
        a.start("a",12); a.start("a",13); a.end("a",14,true); a.end("a",16,true)
        a.start("a",21); a.end("b",23,true)
        a.start("a",30); a.end("a",32,false)
        assertNull(state.snapshot().durationMs)
        a.start("b",100); a.end("b",122,true)
        a.start("c",124); a.end("c",127,true)
        assertEquals(22L,state.snapshot().durationMs)
    }

    @Test fun firstCompletionDespiteCallbackReorderingAndTies() {
        val a = timing()
        val b = timing()
        a.start("a",100); b.start("b",105)
        a.end("a",140,true); b.end("b",108,true)
        assertEquals(3L,state.snapshot().durationMs)
        state.completed(104,108,AttemptDns.SYSTEM)
        assertEquals(3L,state.snapshot().durationMs)
        state.completed(105,108,AttemptDns.SYSTEM)
        assertEquals(AttemptDns.SYSTEM,state.snapshot().observed)
        state.close()
        state.completed(1,2,cf)
        assertEquals(108L,state.snapshot().completedAtMs)
    }

    @Test fun firstFailureCanPrecedeOrFollowTheFirstSuccess() {
        for ((cause,issue) in listOf(CloudflareDns.Busy() to DnsIssue.CAPACITY,
            CloudflareDns.GenerationLost() to DnsIssue.NETWORK_CHANGED, CloudflareDns.Unavailable() to DnsIssue.UNAVAILABLE,
            UnknownHostException("private-token") to DnsIssue.UNRESOLVED)) {
            val s = PlaybackDnsEvidence(200,cf)
            s.failed(201,IOException(cause))
            s.failed(203,cause,TraceResource.MANIFEST)
            s.completed(211,220,cf)
            assertEquals(issue,s.snapshot().issue)
            assertEquals(TraceResource.MANIFEST,s.snapshot().resource)
            assertEquals(1L,s.snapshot().failureAtMs)
            assertEquals(9L,s.snapshot().durationMs)
            assertFalse(Json.encodeToString(s.snapshot()).contains("private"))
        }
        state.completed(10,20,cf)
        for (e in listOf(SocketTimeoutException(), SocketException(), SSLException("TLS"), IOException("HTTP 406"),
            IOException("1002"), java.util.concurrent.CancellationException().apply { initCause(UnknownHostException()) })) state.failed(100,e)
        assertNull(state.snapshot().issue)
        state.failed(3492000,CloudflareDns.Unavailable(),TraceResource.SEGMENT)
        state.failed(3493000,CloudflareDns.Busy())
        assertEquals(3492000L,state.snapshot().failureAtMs)
        assertEquals(DnsIssue.UNAVAILABLE,state.snapshot().issue)
    }

    @Test fun lateLiveDetectionSameGenerationAndSaturatedHistory() {
        var now = 100L
        val history = PlaybackAttemptHistory { now }
        val trace = LivePlaybackTrace()
        val a = history.open(1,AttemptEngine.MEDIA3,cf,"session")
        val first = CallDnsTiming(a.dnsEvidence,cf)
        first.start("secret",102); first.end("secret",105,true)
        trace.beginAttempt(130,7,"session",a.id,a.dnsEvidence)
        val late = CallDnsTiming(a.dnsEvidence,cf)
        late.start("other",110)
        now=151
        val b = history.open(1,AttemptEngine.MEDIA3,AttemptDns.SYSTEM,"session")
        trace.beginAttempt(now,7,"session",b.id,b.dnsEvidence)
        late.end("other",111,true)
        a.dnsEvidence.failed(150,CloudflareDns.Busy())
        a.close()
        b.dnsEvidence.completed(160,180,AttemptDns.SYSTEM)
        now=190
        val error = UnknownHostException("secret")
        b.dnsEvidence.failed(now,error)
        b.loadFault(198,TraceResource.SEGMENT,1,IOException(error))
        repeat(500) {
            b.event(AttemptEvent.LOADING)
            trace.mark(210L+it,AttemptEvent.REOPEN)
        }
        now=750
        val session = checkNotNull(trace.finishSession(now))
        b.close()
        assertNull(trace.finishSession(now))
        assertEquals(listOf(1,2),session.dns.map { it.number })
        assertEquals(listOf(3L,20L),session.dns.map { it.durationMs })
        assertNull(session.dns.first().issue)
        assertEquals(39L,session.dns.last().failureAtMs)
        assertEquals(TraceResource.SEGMENT,session.dns.last().resource)
        assertEquals(session.dns.last(),history.read(1).first().dnsSummary)
        val prefs=mutablePreferencesOf()
        LivePlaybackSessions.save(prefs, session)
        LivePlaybackSessions.save(prefs, session)
        val serialized=Json.encodeToString(session)
        assertFalse(serialized.contains("secret"))
        now+=900000
        history.open(2,AttemptEngine.MEDIA3,cf)
        assertTrue(history.read(1).isEmpty())
        assertEquals(session,LivePlaybackSessions.read(prefs).single())
        val old=mutablePreferencesOf(stringPreferencesKey("live_playback_sessions_v2") to
            Json.encodeToString(listOf(session.copy(dns=emptyList()))))
        assertTrue(LivePlaybackSessions.read(old).single().dns.isEmpty())
    }

    @Test fun fallbackAndConcurrentCloseKeepOriginalBinding() {
        val history = PlaybackAttemptHistory { monotonicDnsMs() }
        val original = history.open(2,AttemptEngine.MEDIA3,AttemptDns.SYSTEM)
        var current = original
        val events = PlaybackConnectionEvents.scopedTo(MediaHttpAccess(MediaHttpPermit(),connectionTrace={current}),AttemptDns.SYSTEM)
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("ok"))
            val child = okhttp3.OkHttpClient.Builder().proxy(Proxy.NO_PROXY).eventListenerFactory(events)
                .addInterceptor { it.proceed(it.request().newBuilder().url(server.url("/")).build()) }.build()
            val parent = child.newBuilder().apply { interceptors().clear() }.addInterceptor {
                current = history.open(2,AttemptEngine.MEDIA3,AttemptDns.CLOUDFLARE)
                PlaybackFallbackCalls.execute(it.call(),child,it.request())
            }.build()
            parent.newCall(Request.Builder().url("https://fixture.invalid").build()).execute().use { assertEquals("ok",it.body.string()) }
            assertEquals(1,server.requestCount)
            assertEquals(AttemptDns.SYSTEM,original.dnsEvidence.snapshot().observed)
            assertNull(current.dnsEvidence.snapshot().durationMs)
            val trace = LivePlaybackTrace()
            trace.beginAttempt(monotonicDnsMs(),1,"fixture",original.id,original.dnsEvidence)
            val saved = List(8) { dnsCaller { original.close(); trace.finishSession(monotonicDnsMs()) } }
                .mapNotNull { it.dnsResult() }.single()
            assertEquals(saved.dns.single(),original.dnsEvidence.snapshot())
            assertEquals(1,server.requestCount)
        }
    }

    @Test fun manualProbeDoesNotMeasurePlaybackAndClosedEvidenceIsImmutable() {
        val dns = CloudflareDns({ _,wire,_,_ -> dnsReply(wire) })
        try {
            assertTrue(dns.probe().a.responded)
            assertNull(state.snapshot().durationMs)
            assertFalse(state.snapshot().started)
            assertEquals(AttemptDns.SYSTEM,resolverMode(okhttp3.Dns.SYSTEM))
            assertEquals(cf,resolverMode(dns))
            val history=PlaybackAttemptHistory { 0L }
            val trace=LivePlaybackTrace()
            repeat(140) {
                val record=history.open(7,AttemptEngine.MEDIA3,cf)
                trace.beginAttempt(it.toLong(),3,"channel",record.id,record.dnsEvidence)
                record.dnsEvidence.completed(1,2,cf)
                record.close()
            }
            val saved=checkNotNull(trace.finishSession(150))
            assertEquals(128,saved.dns.size)
            assertEquals(1,saved.dns.first().number)
            assertEquals(140,saved.dns.last().number)
            assertEquals(3,history.read(7).size)
        } finally { dns.close() }
    }

    @Test fun scopedClientUsesRealListenerOnRedirectAndReusedSocket() {
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"),0)
            val calls=AtomicInteger()
            val dns = object: okhttp3.Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    calls.incrementAndGet()
                    if(hostname.startsWith("fail")) throw CloudflareDns.Busy()
                    return listOf(InetAddress.getByName("127.0.0.1"))
                }
            }
            val history = PlaybackAttemptHistory { android.os.SystemClock.elapsedRealtime() }
            fun open() = history.open(5,AttemptEngine.MEDIA3,AttemptDns.SYSTEM)
            var record=open()
            val url=server.url("/").newBuilder().host("video.example").build()
            val next=url.newBuilder().host("audio.example").build()
            val client=PlayerPlaybackNetworking.createHttpClient(sourceUrl=url.toString(),
                baseClient=PlayerPlaybackNetworking.playbackHttpClient.newBuilder().proxy(Proxy.NO_PROXY).dns(dns).build(),
                httpAccess=MediaHttpAccess(MediaHttpPermit(), connectionTrace={record}))
            fun request(target: okhttp3.HttpUrl) = client.newCall(Request.Builder().url(target).build())
                .execute().use { it.body.string() }
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location",next))
            repeat(3) { server.enqueue(MockResponse().setBody("ok")) }
            assertEquals("ok",request(url))
            val timeline=record.snapshot(android.os.SystemClock.elapsedRealtime())
            assertNotNull(timeline.dnsSummary?.durationMs)
            assertEquals(AttemptDns.UNOBSERVED,timeline.dnsSummary?.observed)
            assertTrue(timeline.events.any { it.value==302L })
            assertTrue(timeline.events.any { it.value==200L })
            record.close(); record=open()
            request(next)
            assertNull(record.dnsEvidence.snapshot().durationMs)
            request(server.url("/").newBuilder().host("127.0.0.1").build())
            assertEquals(2,calls.get())
            assertEquals(4,server.requestCount)
            assertThrows(CloudflareDns.Busy::class.java) { request(url.newBuilder().host("fail.example").build()) }
            assertEquals(DnsIssue.CAPACITY,record.dnsEvidence.snapshot().issue)
            assertEquals(4,server.requestCount)
        }
    }
}
