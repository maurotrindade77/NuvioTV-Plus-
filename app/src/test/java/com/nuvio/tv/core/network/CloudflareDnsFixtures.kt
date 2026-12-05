package com.nuvio.tv.core.network

import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.xbill.DNS.AAAARecord
import org.xbill.DNS.ARecord
import org.xbill.DNS.CNAMERecord
import org.xbill.DNS.DClass
import org.xbill.DNS.Flags
import org.xbill.DNS.Message
import org.xbill.DNS.Name
import org.xbill.DNS.Rcode
import org.xbill.DNS.SOARecord
import org.xbill.DNS.Section
import org.xbill.DNS.Type

internal const val DNS_TEST_HOST = "stream.example"
private val zone = Name.fromString("example.")

internal fun dnsReply(
    wire: ByteArray,
    code: Int = Rcode.NOERROR,
    ttl: Long = 3,
    empty: Boolean = false,
    lastOctet: Byte = 5,
    cnameTtl: Long? = null,
): ByteArray {
    val query = Message(wire)
    val question = query.question
    val response = Message(query.header.id)
    response.header.setFlag(Flags.QR.toInt())
    response.header.rcode = code
    response.addRecord(question, Section.QUESTION)
    if (code == Rcode.NXDOMAIN || empty) {
        response.addRecord(SOARecord(zone, DClass.IN, ttl, zone, zone, 1, 1, 1, 1, ttl), Section.AUTHORITY)
    } else if (code == Rcode.NOERROR) {
        val recordName = if (cnameTtl == null) question.name else Name.fromString("canonical.example.").also {
            response.addRecord(CNAMERecord(question.name, DClass.IN, cnameTtl, it), Section.ANSWER)
        }
        val record = when (question.type) {
            Type.A -> ARecord(recordName, DClass.IN, ttl, InetAddress.getByAddress(byteArrayOf(10, 0, 0, lastOctet)))
            else -> AAAARecord(recordName, DClass.IN, ttl, InetAddress.getByAddress(
                ByteArray(16).also { it[0] = 0x20; it[15] = lastOctet }
            ))
        }
        response.addRecord(record, Section.ANSWER)
    }
    return response.toWire()
}

internal fun dnsFamily(wire: ByteArray): Int = Message(wire).question.type

internal fun CountDownLatch.awaitDns() = assertTrue("Timed out waiting for DNS test event", await(5, TimeUnit.SECONDS))

internal fun <T> dnsCaller(work: () -> T): FutureTask<T> =
    FutureTask { work() }.also { task -> thread(isDaemon = true) { task.run() } }

internal fun <T> FutureTask<T>.dnsResult(): T = get(5, TimeUnit.SECONDS)

internal fun FutureTask<*>.dnsFailure(): Throwable =
    assertThrows(ExecutionException::class.java) { dnsResult() }.cause!!

internal fun waitForDns(condition: () -> Boolean) {
    val deadline = testDnsTimeMs() + 5000
    while (!condition()) {
        assertTrue("Timed out waiting for DNS state", testDnsTimeMs() < deadline)
        LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1))
    }
}

internal fun testDnsTimeMs(): Long = TimeUnit.NANOSECONDS.toMillis(System.nanoTime())
