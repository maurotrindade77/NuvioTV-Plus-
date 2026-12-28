package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.network.MediaHttpAccess
import com.nuvio.tv.core.network.MediaHttpPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.io.IOException
import java.net.InetAddress

fun main() {
  val h = PlaybackAttemptHistory { 0L }
  val r = h.open(1, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
  val access = MediaHttpAccess(MediaHttpPermit(), connectionTrace = { r })
  fun seek() = checkNotNull(r.requestSeek(SeekOrigin.STEP, 152288, 142138, SeekSync.PREVIOUS, false))
  fun last() = checkNotNull(r.snapshot(0).summary).seeks.last()
  MockWebServer().use { server ->
    server.start(InetAddress.getByName("127.0.0.1"), 0)
    val url = server.url("/video.mp4")
    var cancelAfterHeaders = false
    val client = OkHttpClient.Builder()
      .eventListenerFactory(PlaybackConnectionEvents.scopedTo(access))
      .checkProgressiveMedia(url.toString()) { it.command }
      .addNetworkInterceptor { chain ->
         chain.proceed(chain.request()).also {
            if (cancelAfterHeaders) chain.call().cancel()
         }
      }.build()
    fun request() = client.newCall(Request.Builder().url(url).header("Range", "bytes=160-191").build())
    fun partial(start: Int) = MockResponse().setResponseCode(206).setBody("x".repeat(32))
        .setHeader("Content-Type", "video/mp4").setHeader("Content-Range", "bytes $start-${start+31}/4096")
    val unknown = request()
    seek()
    val stale = request()
    seek()
    server.enqueue(MockResponse().setResponseCode(502))
    server.enqueue(partial(0))
    server.enqueue(partial(160))
    server.enqueue(partial(160))
    server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/m.mp4"))
    server.enqueue(partial(160))
    request().execute().use { check(it.code == 502) }
    val err = runCatching { stale.execute().use { it.body.bytes() } }.exceptionOrNull()
    check(err is MediaIntervalFailure && err.reason == IntervalIssue.RANGE)
    check(last().recoveredRange == null)
    unknown.execute().use { check(it.body.bytes().size == 32) }
    check(last().recoveredRange == null)
    val canceled = request()
    cancelAfterHeaders = true
    try { canceled.execute().use { it.body.bytes() } } catch (_: IOException) { }
    check(canceled.isCanceled())
    check(server.requestCount == 4)
    check(last().recoveredRange == null)
    cancelAfterHeaders = false
    request().execute().use { check(it.body.bytes().size == 32) }
    check(last().recoveredRange?.value == 206L && last().recoveredRange?.metrics?.startsWith("cmd=2 checked=partial") == true)
    check(last().ready == null && last().outcome == null)
    check(server.requestCount == 6)
    println("OK requests=6 invalidOld=rejected unknown=unassigned canceledAfterHeaders=ignored redirect=302/206 checked=2 ready=false")
  }
}
