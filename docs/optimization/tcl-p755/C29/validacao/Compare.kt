@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.nuvio.tv.ui.screens.player

import android.net.Uri
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import com.nuvio.tv.core.network.MediaHttpAccess
import com.nuvio.tv.core.network.MediaHttpPermit
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.hls.playlist.*
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.*
import java.io.File
import java.net.InetAddress
import okhttp3.mockwebserver.*
import org.objenesis.ObjenesisStd
import org.junit.*

class Compare {
    private val fixture=PlaybackRedirectTest()
    @Before fun setup() = fixture.installUriFixture()
    @After fun stop() = fixture.removeUriFixture()
    @Test fun approvedRequests() {
        File("origin.csv").printWriter().use { out ->
            out.println("path,server_needs_referer,reader,gets,referer_at_segment,final_response")
            for(path in listOf("same","same307","other","other307")) for(requireHeader in listOf(false,true)) for(app in listOf("dev","C28")) {
                MockWebServer().use { a -> MockWebServer().use { b ->
                    for(s in listOf(a,b)) s.start(InetAddress.getByName("127.0.0.1"),0)
                    val end=if(path.startsWith("other")) b else a
                    val redirect=path.endsWith("307")
                    val header="https://example.org/"
                    val headers=mapOf("Referer" to header, "Accept-Language" to "pt-BR")
                    val served=end.url("/object.ts")
                    var observed=false
                    val d=object : Dispatcher() {
                        override fun dispatch(request: RecordedRequest):MockResponse {
                            if(request.path=="/start.ts") return MockResponse().setResponseCode(307).setHeader("Location",served)
                            observed=request.getHeader("Referer")==header
                            return if (requireHeader && !observed) MockResponse().setResponseCode(404).setHeader("Cache-Control","no-store")
                                else MockResponse().setBody("fixture")
                        }
                    }
                    a.dispatcher=d
                    b.dispatcher=d
                    val uri=if(redirect) a.url("/start.ts") else served
                    val spec=DataSpec.Builder().setUri(Uri.parse(uri.toString())).build()
                    val ds=if(app=="dev") study.dev.HlsParameterSetInitDataSource.Factory(study.dev.PlayerPlaybackNetworking.createHttpDataSourceFactory(headers)).createDataSource()
                        else HlsParameterSetInitDataSource.Factory(PlayerPlaybackNetworking.createHttpDataSourceFactory(headers,
                            sourceUrl=a.url("/live.m3u8").toString(),httpAccess=MediaHttpAccess(MediaHttpPermit(), resource="HLS"))).createDataSource()
                    var status=200
                    try {
                        ds.open(spec)
                        val buffer=ByteArray(128)
                        var bytes=0
                        while(true){
                            val n=ds.read(buffer,0,buffer.size)
                            if(n<0) break
                            bytes+=n
                        }
                        check(bytes==7)
                    } catch(e:InvalidResponseCodeException) {
                        status=e.responseCode
                    } finally { ds.close() }
                    val requests=a.requestCount+b.requestCount
                    val last=end.takeRequest()
                    val delivered=if(redirect && a===end) end.takeRequest() else last
                    check(delivered.getHeader("Accept-Language")=="pt-BR")
                    check(delivered.path=="/object.ts")
                    out.println("$path,$requireHeader,$app,$requests,$observed,$status")
                    check(requests==if(redirect)2 else 1)
                    check(observed==(app=="dev" || a===end))
                    check(status==if(requireHeader && !observed)404 else 200)
                }}
            }
        }
    }
}
