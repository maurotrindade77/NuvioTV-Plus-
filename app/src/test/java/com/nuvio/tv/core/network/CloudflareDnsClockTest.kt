package com.nuvio.tv.core.network

import android.os.SystemClock
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.assertEquals
import org.junit.Test

class CloudflareDnsClockTest {
    @Test
    fun `default session and resolver expire cached answers after elapsed time advances`() {
        val elapsed = AtomicLong(100_000)
        val queries = AtomicInteger()
        mockkStatic(SystemClock::class)
        try {
            every { SystemClock.elapsedRealtime() } answers { elapsed.get() }
            val resolver = CloudflareDns(send = { _, query, _, _ ->
                queries.incrementAndGet()
                dnsReply(query, ttl = 3)
            })
            try {
                val session = AppDns.Session(true, createResolver = { resolver })
                session.dns.lookup(DNS_TEST_HOST)
                assertEquals(2, queries.get())
                elapsed.addAndGet(2_999)
                session.dns.lookup(DNS_TEST_HOST)
                assertEquals(2, queries.get())
                elapsed.addAndGet(1)
                session.dns.lookup(DNS_TEST_HOST)
                assertEquals(4, queries.get())
            } finally {
                resolver.close()
            }
        } finally {
            unmockkStatic(SystemClock::class)
        }
    }
}
