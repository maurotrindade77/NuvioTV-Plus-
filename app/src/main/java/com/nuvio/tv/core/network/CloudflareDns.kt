package com.nuvio.tv.core.network

// Adapted from Nuvio Native Legacy by Mauro Trindade (GPL-3.0).
// https://github.com/maurotrindade77/nuvio-plus/tree/8425838a2331fac9e5008087f24946d2f23cd23e/docs/features/dns-cloudflare

import android.os.SystemClock
import java.io.IOException
import java.io.InterruptedIOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.LinkedHashMap
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import okhttp3.Dns
import org.xbill.DNS.AAAARecord
import org.xbill.DNS.ARecord
import org.xbill.DNS.Address
import org.xbill.DNS.CNAMERecord
import org.xbill.DNS.DClass
import org.xbill.DNS.Flags
import org.xbill.DNS.Message
import org.xbill.DNS.Name
import org.xbill.DNS.Opcode
import org.xbill.DNS.Rcode
import org.xbill.DNS.Record
import org.xbill.DNS.SOARecord
import org.xbill.DNS.Section
import org.xbill.DNS.Type

internal class CloudflareDns(
    private val exchange: DohSender,
    private val now: () -> Long = ::monotonicDnsMs,
    private val closeTransport: () -> Unit = {},
    private val limits: Limits = Limits(),
    private val workers: Workers = sharedWorkers,
) : Dns {
    // Raw wire transports have no HTTP caching metadata.
    constructor(
        send: (Int, ByteArray, Long, DohCancellation) -> ByteArray,
        now: () -> Long = ::monotonicDnsMs,
        closeTransport: () -> Unit = {},
        limits: Limits = Limits(),
        workers: Workers = sharedWorkers,
    ) : this(DohSender { endpoint, wire, timeout, cancel ->
        DohResponse(send(endpoint, wire, timeout, cancel))
    }, now, closeTransport, limits, workers)

    internal sealed class LookupFailure(message: String) : UnknownHostException(message)
    internal class Unavailable : LookupFailure("Cloudflare DNS (DoH) unavailable")
    internal class Busy : LookupFailure("Cloudflare DNS (DoH) is busy")
    internal class GenerationLost : LookupFailure("Cloudflare DNS (DoH) network changed")
    private class InvalidHost : LookupFailure("Cloudflare DNS: no address for hostname")
    private class InvalidAnswer : IOException()

    internal data class Limits(
        val activeNames: Int = 4,
        val waitingNames: Int = 24,
        val queueWaitMs: Long = 750L,
        val secondFamilyMs: Long = 300L,
    ) {
        init {
            require(activeNames in 1..24 && waitingNames in 0..24)
            require(queueWaitMs in 1..750 && secondFamilyMs in 1..300)
        }
    }

    internal class Workers(
        parallelism: Int = 5,
        queueSize: Int = 10,
        newThread: (Family, Runnable) -> Thread = { family, task ->
            Thread(task, "nuvio-doh-${family.name}").apply { isDaemon = true }
        },
    ) {
        private val pools = Family.entries.associateWith { family ->
            ThreadPoolExecutor(
                parallelism, parallelism, 30, TimeUnit.SECONDS,
                ArrayBlockingQueue(queueSize),
                { task -> newThread(family, task) }
            ).apply { allowCoreThreadTimeOut(true) }
        }

        fun execute(family: Family, task: FutureTask<Unit>) = pools.getValue(family).execute(task)
        fun remove(family: Family, task: FutureTask<Unit>) = pools.getValue(family).remove(task)
        fun shutdown() = pools.values.forEach { it.shutdownNow() }
    }

    internal enum class Family(val type: Int) { A(Type.A), AAAA(Type.AAAA) }
    enum class QueryState { ADDRESSES, NO_ADDRESSES, TIMEOUT, NO_RESPONSE }

    data class QueryProbe(
        val state: QueryState = QueryState.NO_RESPONSE,
        val route: String? = null,
        val elapsedMs: Int = 0,
        val addresses: List<String> = emptyList(),
    ) {
        val firstAddress: String? get() = addresses.firstOrNull()
        val alternate: Boolean get() = route != null && route != ENDPOINTS.first()
        val responded: Boolean get() = state == QueryState.ADDRESSES || state == QueryState.NO_ADDRESSES
    }

    data class Probe(
        val a: QueryProbe = QueryProbe(),
        val aaaa: QueryProbe = QueryProbe(),
        val elapsedMs: Int = 0,
    )

    private data class Answer(
        val addresses: List<InetAddress>,
        val expires: Long,
        val nxDomain: Boolean = false,
    )

    private data class FamilyResult(val probe: QueryProbe, val answer: Answer? = null, val skippedUntil: Long? = null)
    private data class Cached(val answer: Answer?, val expires: Long)

    private class FamilyWork {
        val cancellation = DohCancellation()
        var task: FutureTask<Unit>? = null
        var result: FamilyResult? = null
    }

    private class Flight(
        val name: Name,
        val deadline: Long,
        val queueUntil: Long,
        val diagnostic: Boolean,
    ) {
        val families = Family.entries.associateWith { FamilyWork() }
        var waiters = 0
        var startedAt: Long? = null
        var finishedAt: Long? = null
        var answerBy: Long = deadline
        var failure: LookupFailure? = null
        var cached: Cached? = null

        val nextDeadline: Long get() = if (startedAt == null) queueUntil else answerBy
    }

    private val lock = Object()
    private val cache = LinkedHashMap<Name, Cached>(64, 0.75f, true)
    private val flights = HashMap<Name, Flight>()
    private val waiting = ArrayDeque<Flight>()
    private var active = 0
    private var diagnostic: Flight? = null
    private val cooldown = Family.entries.associateWith { LongArray(ENDPOINTS.size) { Long.MIN_VALUE } }
    @Volatile private var closed = false

    internal data class Load(val active: Int, val waiting: Int, val callers: Int)

    internal fun load(): Load = synchronized(lock) {
        Load(active, waiting.size, flights.values.sumOf { it.waiters })
    }

    fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            flights.values.toList().forEach { finish(it, GenerationLost()) }
            diagnostic?.let { finish(it, GenerationLost()) }
            cache.clear()
        }
        closeTransport()
    }

    override fun lookup(hostname: String): List<InetAddress> = lookup(hostname, now() + TOTAL_MS)

    fun lookup(hostname: String, deadline: Long): List<InetAddress> {
        val host = normalize(hostname)
        localAddresses(host)?.let { return it }
        val name = try { Name.fromString(host, Name.root) }
        catch (_: IOException) { throw InvalidHost() }
        return resolve(name, deadline).addresses.ifEmpty { throw InvalidHost() }
    }

    private fun resolve(name: Name, deadline: Long): Answer = synchronized(lock) {
        if (Thread.currentThread().isInterrupted || now() >= deadline) throw Unavailable()
        if (closed) throw GenerationLost()
        cache[name]?.let {
            if (it.expires > now()) return@synchronized it.answer ?: throw Unavailable()
            cache.remove(name)
        }
        expireAndPromote()
        val flight = flights[name] ?: enqueue(name, deadline)
        await(flight, deadline)
        flight.cached?.answer ?: throw Unavailable()
    }

    private fun traceLoad() {
        if (android.os.Build.VERSION.SDK_INT >= 29 && android.os.Trace.isEnabled()) {
            android.os.Trace.setCounter("Nuvio DoH queued names", waiting.size.toLong())
            android.os.Trace.setCounter("Nuvio DoH active names", active.toLong())
        }
    }

    private fun enqueue(name: Name, deadline: Long): Flight {
        if (active >= limits.activeNames && waiting.size >= limits.waitingNames) throw Busy()
        val time = now()
        // A full transport cooldown applies to every new name. Reject locally
        // without scheduling either worker or evicting a good answer from the LRU.
        // Valid cache hits and existing flights have already been handled.
        if (cooldown.values.all { routes -> routes.all { it > time } }) throw Unavailable()
        val flight = Flight(name, deadline, minOf(deadline, time + limits.queueWaitMs), diagnostic = false)
        flights[name] = flight
        if (active < limits.activeNames) start(flight) else waiting.addLast(flight)
        traceLoad()
        return flight
    }

    fun probe(started: Long = now()): Probe {
        val deadline = started + TOTAL_MS
        return synchronized(lock) {
            if (closed) throw GenerationLost()
            if (now() >= deadline) {
                val duration = elapsed(started, now())
                val timeout = QueryProbe(QueryState.TIMEOUT, elapsedMs = duration)
                return@synchronized Probe(timeout, timeout, duration)
            }
            val flight = diagnostic ?: Flight(
                Name.fromString(PROBE_HOST, Name.root), deadline, deadline, diagnostic = true
            ).also {
                diagnostic = it
                start(it)
            }
            try {
                await(flight, deadline)
            } catch (_: Busy) {
                val duration = elapsed(started, now())
                val noResponse = QueryProbe(elapsedMs = duration)
                return@synchronized Probe(noResponse, noResponse, duration)
            }
            Probe(
                flight.families.getValue(Family.A).result!!.probe,
                flight.families.getValue(Family.AAAA).result!!.probe,
                elapsed(started, now()),
            )
        }
    }

    // Only lookups and explicit probes wait. Workers publish results, release
    // admissions and start queued names without waiting for each other.
    private fun await(flight: Flight, callerDeadline: Long) {
        flight.waiters++
        try {
            while (flight.finishedAt == null) {
                expireAndPromote()
                if (flight.finishedAt != null) break
                val remaining = minOf(callerDeadline, flight.nextDeadline) - now()
                if (remaining <= 0) {
                    if (flight.startedAt == null) throw Busy()
                    throw Unavailable()
                }
                lock.wait(remaining)
            }
            flight.failure?.let { throw it }
            if (closed) throw GenerationLost()
            if (flight.finishedAt!! > callerDeadline) throw Unavailable()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw Unavailable()
        } finally {
            flight.waiters--
            if (flight.waiters == 0 && flight.finishedAt == null) {
                finish(flight, Unavailable())
                expireAndPromote()
            }
        }
    }

    private fun expireAndPromote() {
        val time = now()
        waiting.filter { time >= it.queueUntil }.forEach { finish(it, Busy()) }
        flights.values.filter { it.startedAt != null && time >= it.nextDeadline }
            .forEach { finish(it) }
        diagnostic?.let { if (time >= it.deadline) finish(it) }
        while (!closed && active < limits.activeNames && waiting.isNotEmpty()) {
            start(waiting.removeFirst())
        }
    }

    private fun start(flight: Flight) {
        flight.startedAt = now()
        if (!flight.diagnostic) {
            active++
            traceLoad()
        }
        try {
            for ((family, work) in flight.families) {
                val task = FutureTask {
                    runFamily(flight, family, work)
                }
                work.task = task
                workers.execute(family, task)
            }
        } catch (_: RejectedExecutionException) {
            finish(flight, Busy())
        }
    }

    private fun runFamily(flight: Flight, family: Family, work: FamilyWork) {
        val result = try {
            query(flight, family, work.cancellation)
        } catch (_: RuntimeException) {
            synchronized(lock) {
                if (flight.finishedAt == null) finish(flight, Unavailable())
                expireAndPromote()
            }
            return
        }
        synchronized(lock) {
            val finished = now()
            if (flight.finishedAt != null) return
            if (finished < flight.nextDeadline) {
                work.result = result
                if (!flight.diagnostic && result.probe.state == QueryState.ADDRESSES) {
                    flight.answerBy = minOf(flight.answerBy, finished + limits.secondFamilyMs)
                }
            }
            if (flight.families.values.all { it.result != null }) finish(flight)
            expireAndPromote()
            lock.notifyAll()
        }
    }

    private fun finish(flight: Flight, failure: LookupFailure? = null) {
        val finished = now()
        flight.finishedAt = if (failure == null) minOf(finished, flight.nextDeadline) else finished
        flight.failure = failure
        for ((family, work) in flight.families) {
            if (work.result == null) {
                work.cancellation.cancel()
                work.task?.let {
                    it.cancel(false)
                    workers.remove(family, it)
                }
                if (failure == null) {
                    work.result = FamilyResult(QueryProbe(QueryState.TIMEOUT, elapsedMs = elapsed(flight.startedAt!!, finished)))
                }
            }
        }
        if (flight.diagnostic) {
            diagnostic = null
        } else {
            if (flight.startedAt != null) active-- else waiting.remove(flight)
            flights.remove(flight.name)
            traceLoad()
            if (failure == null) {
                val cached = combine(flight, finished)
                flight.cached = cached
                if (cached.expires > finished) {
                    cache[flight.name] = cached
                    if (cache.size > MAX_CACHE) cache.remove(cache.keys.first())
                }
            }
        }
        lock.notifyAll()
    }

    private fun combine(flight: Flight, finished: Long): Cached {
        val responses = Family.entries.mapNotNull { flight.families.getValue(it).result?.answer }
        val addresses = responses.flatMap { it.addresses }.distinct()
        if (addresses.isNotEmpty()) {
            val expires = if (responses.size < 2 || responses.any { it.nxDomain }) {
                minOf(finished + PARTIAL_MS, responses.filter { it.addresses.isNotEmpty() }.minOf { it.expires })
            } else {
                responses.minOf { it.expires }
            }
            return Cached(Answer(addresses, expires), expires)
        }
        // A valid NXDOMAIN covers the name. A single NODATA reply only covers
        // its own family and cannot establish a negative answer for the name.
        val negative = responses.filter { it.nxDomain }.ifEmpty { responses.takeIf { it.size == 2 }.orEmpty() }
        if (negative.isEmpty()) {
            // Only a fully synthetic refusal can be shortened. Any attempted exchange,
            // malformed reply, cancellation or timeout retains the usual protection.
            val skipped = flight.families.values.mapNotNull { it.result?.skippedUntil }
            val expires = finished + FAILURE_MS
            return Cached(null, if (skipped.size == Family.entries.size) minOf(expires, skipped.min()) else expires)
        }
        val expires = negative.minOf { it.expires }
        return Cached(Answer(emptyList(), expires, nxDomain = negative.first().nxDomain), expires)
    }

    private fun query(flight: Flight, family: Family, cancellation: DohCancellation): FamilyResult {
        val start = flight.startedAt!!
        val request = Message.newQuery(Record.newRecord(flight.name, family.type, DClass.IN))
        val wire = request.toWire()
        var timedOut = false
        var skipped = 0
        var nextRoute = Long.MAX_VALUE
        for (endpoint in ENDPOINTS.indices) {
            val remaining = flight.deadline - now()
            if (remaining <= 0) {
                timedOut = true
                break
            }
            if (cancellation.cancelled || closed || Thread.currentThread().isInterrupted) break
            val routeCooldown = cooldown.getValue(family)
            if (!flight.diagnostic) {
                val until = synchronized(lock) { routeCooldown[endpoint] }
                if (until > now()) {
                    skipped++
                    nextRoute = minOf(nextRoute, until)
                    continue
                }
            }
            val reply = try {
                exchange.exchange(endpoint, wire, minOf(remaining, ATTEMPT_MS), cancellation)
            } catch (error: IOException) {
                if (cancellation.cancelled || closed || Thread.currentThread().isInterrupted) break
                if (error is InterruptedIOException) timedOut = true
                if (!flight.diagnostic) synchronized(lock) {
                    if (!cancellation.cancelled && !closed) routeCooldown[endpoint] = now() + COOLDOWN_MS
                }
                continue
            }
            val answer = try { decode(request, reply) } catch (_: IOException) { continue }
            val state = if (answer.addresses.isEmpty()) QueryState.NO_ADDRESSES else QueryState.ADDRESSES
            val addresses = if (flight.diagnostic) answer.addresses.mapNotNull { it.hostAddress }.distinct() else emptyList()
            return FamilyResult(QueryProbe(state, ENDPOINTS[endpoint], elapsed(start, now()), addresses), answer)
        }
        val state = if (timedOut) QueryState.TIMEOUT else QueryState.NO_RESPONSE
        return FamilyResult(QueryProbe(state, elapsedMs = elapsed(start, now())),
            skippedUntil = nextRoute.takeIf { skipped == ENDPOINTS.size })
    }

    private fun elapsed(start: Long, end: Long): Int =
        (end - start).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()

    private fun decode(request: Message, reply: DohResponse): Answer {
        val msg = Message(reply.wire)
        val head = msg.header
        val question = request.question
        if (head.id != request.header.id || !head.getFlag(Flags.QR.toInt()) ||
            head.opcode != Opcode.QUERY || head.getFlag(Flags.TC.toInt()) ||
            msg.getSection(Section.QUESTION).size != 1 || msg.question != question) throw InvalidAnswer()
        if (msg.rcode != Rcode.NOERROR && msg.rcode != Rcode.NXDOMAIN) throw InvalidAnswer()
        val received = now()
        val records = msg.getSection(Section.ANSWER).filter { it.dClass == DClass.IN }
        val visited = HashSet<Name>()
        var canonical = question.name
        // RFC 8484 §5.1: discount the age of each response before applying local limits.
        fun expires(raw: Long, cap: Long): Long {
            val remaining = (raw - reply.ageSeconds).coerceIn(0L, cap) * 1000L
            return received.coerceAtMost(Long.MAX_VALUE - remaining) + remaining
        }
        var ttl = Long.MAX_VALUE
        while (visited.add(canonical) && visited.size <= MAX_ALIASES) {
            val aliases = records.filterIsInstance<CNAMERecord>().filter { it.name == canonical }
            if (aliases.isEmpty()) {
                val rr = records.filter { it.name == canonical && it.type == question.type }
                if (rr.isNotEmpty() && msg.rcode == Rcode.NOERROR) return Answer(rr.map {
                    when (it) {
                        is ARecord -> it.address
                        is AAAARecord -> it.address
                        else -> throw InvalidAnswer()
                    }
                }.distinct(), expires(minOf(ttl, rr.minOf { it.ttl }), MAX_TTL))
                val negative = msg.getSection(Section.AUTHORITY).filterIsInstance<SOARecord>()
                    .filter { it.dClass == DClass.IN && canonical.subdomain(it.name) }
                    .minOfOrNull { minOf(it.ttl, it.minimum) } ?: 0
                return Answer(emptyList(), expires(minOf(ttl, negative), NEGATIVE_TTL), msg.rcode == Rcode.NXDOMAIN)
            }
            val next = aliases.first().target
            if (aliases.any { it.target != next }) throw InvalidAnswer()
            ttl = minOf(ttl, aliases.minOf { it.ttl })
            canonical = next
        }
        throw InvalidAnswer()
    }

    companion object {
        internal const val PROBE_HOST = "example.com"
        internal const val TOTAL_MS = 8000L
        internal val ENDPOINTS = listOf("1.1.1.1", "1.0.0.1", "2606:4700:4700::1111", "2606:4700:4700::1001")
        private const val ATTEMPT_MS = 1000L
        private const val COOLDOWN_MS = 15_000L
        private const val MAX_TTL = 300L
        private const val NEGATIVE_TTL = 60L
        private const val PARTIAL_MS = 5000L
        private const val FAILURE_MS = 5000L
        private const val MAX_CACHE = 256
        private const val MAX_ALIASES = 16
        private val sharedWorkers by lazy { Workers() }

        internal fun normalize(hostname: String) = hostname.trimEnd('.').removeSurrounding("[", "]")

        internal fun localAddresses(host: String): List<InetAddress>? {
            val literal = Address.toByteArray(host, Address.IPv4) ?: Address.toByteArray(host, Address.IPv6)
            if (literal != null) return listOf(InetAddress.getByAddress(literal))
            if (host.equals("localhost", true) || host.endsWith(".localhost", true)) return listOf(
                InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)),
                InetAddress.getByAddress(ByteArray(16).also { it[15] = 1 }),
            )
            return null
        }

        fun create(): CloudflareDns {
            val routes = CloudflareDohTransport()
            return CloudflareDns(exchange = DohSender(routes::send), closeTransport = routes::close)
        }
    }
}

internal fun monotonicDnsMs(): Long = SystemClock.elapsedRealtime()
