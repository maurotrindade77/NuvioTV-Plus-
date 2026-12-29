package com.nuvio.tv.ui.screens.livetv

import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.MockResponse
import java.util.concurrent.TimeUnit
import java.time.Instant
import okio.Buffer
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

private val now = Instant.parse("2026-12-29T05:00:00Z").toEpochMilli()
private fun body() = ByteArrayOutputStream().apply {
    val xml = """
        <tv><channel id="one"><display-name>ESPN</display-name></channel>
        <programme channel="one" start="20261229043000 +0000" stop="20261229063000 +0000">
        <title>A x B - Campeonato Inglês</title></programme></tv>
        """.trimIndent()
    GZIPOutputStream(this).use { it.write(xml.toByteArray()) }
}.toByteArray()
fun main() = runBlocking {
    val client = compiledClient()
    MockWebServer().use { local ->
        val request = Request.Builder().url(local.url("/guia")).build()
        var saved = SportsBudget()
        var saves = 0
        fun reopen(): ScheduleCache {
            val b = SportsBudget(saved.attempts.toMutableList(), saved.next, saved.failures)
            return ScheduleCache(b) {
                saved = SportsBudget(b.attempts.toMutableList(), b.next, b.failures)
                saves++
            }
        }
        var cache = reopen()
        repeat(8) { local.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After","0")) }
        repeat(3600) {
            if (it%300 == 0) cache = reopen()
            val result = cache.get(now + it*1000,client,request)
            check(result.unavailable)
        }
        check(local.requestCount == 4 && saves == 8) { "requests=${local.requestCount}, saves=$saves" }
        println("HTTP 503 Retry-After 0, 3600 chamadas, 12 ciclos simulados, ${local.requestCount} consultas")
    }
    MockWebServer().use { local ->
        val request = Request.Builder().url(local.url("/guia")).build()
        val feed = body()
        repeat(32) {
            val cache = ScheduleCache(SportsBudget()) {}
            local.enqueue(MockResponse().setBody(Buffer().write(feed)))
            val results = (1..24).map { async(Dispatchers.IO) { cache.get(now,client,request) } }.awaitAll()
            check(results.all { it.events.size == 1 && !it.unavailable })
            check(local.requestCount == it+1)
        }
        println("32 grupos independentes de 24 chamadas, ${local.requestCount} consultas")
    }
    MockWebServer().use { local ->
        val request = Request.Builder().url(local.url("/guia")).build()
        val cache = ScheduleCache(SportsBudget()) {}
        local.enqueue(MockResponse().setBody(Buffer().write(body())).setBodyDelay(300, TimeUnit.MILLISECONDS))
        val leader = async(Dispatchers.IO) { cache.get(now,client,request) }
        check(local.takeRequest(5,TimeUnit.SECONDS)!=null)
        val others = (1..24).map { async(Dispatchers.IO) { cache.get(now,client,request) } }
        leader.cancel()
        others.take(12).forEach{ it.cancel() }
        check(others.drop(12).awaitAll().all { it.events.size==1 })
        check(leader.isCancelled && local.requestCount == 1)
        println("Cancelamento durante a leitura e na fila, 12 leitores finais com dados, ${local.requestCount} consulta")
    }
    client.connectionPool.evictAll()
    client.dispatcher.executorService.shutdown()
}
