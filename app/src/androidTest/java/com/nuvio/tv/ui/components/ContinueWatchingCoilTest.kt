package com.nuvio.tv.ui.components

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import coil3.ImageLoader
import coil3.Uri
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.SuccessResult
import com.nuvio.tv.core.image.CustomPosterFallbackInterceptor
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ContinueWatchingCoilTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun prefetchIsReusedAndAModifiedFallbackHasItsOwnCacheIdentity() {
        runBlocking {
            val requests = ConcurrentLinkedQueue<String>()
            val loader = loader(requests)
            try {
                for (blur in listOf(false, true)) {
                    val thumbnail = "fixture://thumb/$blur"
                    val post = "fixture://poster/$blur"
                    val artwork = ContinueWatchingArtworkRequest(thumbnail, 64, 64, blur, post)
                    val prefetchRequest = artwork.build(context)
                    val prefetched = loader.execute(prefetchRequest) as SuccessResult
                    val prefetchKey = prefetchRequest.continueWatchingMemoryCacheKey()
                    assertEquals(prefetchKey, prefetched.memoryCacheKey)
                    assertNotNull(loader.memoryCache?.get(prefetchKey))
                    val visible = loader.execute(artwork.build(context, enableCrossfade = true)) as SuccessResult
                    assertEquals(DataSource.MEMORY_CACHE, visible.dataSource)

                    val changedFallback = ContinueWatchingArtworkRequest(thumbnail, 64, 64, blur, "$post/updated")
                    assertEquals(DataSource.NETWORK, (loader.execute(changedFallback.build(context)) as SuccessResult).dataSource)
                    assertEquals(2, requests.count { it == thumbnail })

                    val noFallback = ContinueWatchingArtworkRequest(thumbnail, 64, 64, blur, "")
                    val selfFallback = ContinueWatchingArtworkRequest(thumbnail, 64, 64, blur, thumbnail)
                    val noFallbackKey = noFallback.build(context).continueWatchingMemoryCacheKey()
                    assertEquals(noFallbackKey, selfFallback.build(context).continueWatchingMemoryCacheKey())
                    assertFalse(noFallbackKey.extras.containsKey(CustomPosterFallbackInterceptor.FALLBACK_URL_KEY))
                }
            } finally {
                loader.shutdown()
            }
        }
    }

    @Test
    fun prefetchAndCardRecoverAThumbnailFailureUsingTheOriginalPoster() {
        runBlocking {
            val requests = ConcurrentLinkedQueue<String>()
            val loader = loader(requests)
            try {
                val artwork = ContinueWatchingArtworkRequest("fixture://broken", 64, 64, false, "fixture://poster")
                loader.execute(artwork.build(context)) as SuccessResult
                loader.execute(artwork.build(context, enableCrossfade = true)) as SuccessResult
                assertEquals(1, requests.count { it == "fixture://poster" })
            } finally {
                loader.shutdown()
            }
        }
    }

    private fun loader(requests: ConcurrentLinkedQueue<String>): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(CustomPosterFallbackInterceptor())
            add(Fetcher.Factory<Uri> { data, _, _ ->
                if (data.scheme != "fixture") {
                    null
                } else {
                    Fetcher {
                        val url = data.toString()
                        requests += url
                        if (url == "fixture://broken") throw IOException("Broken thumbnail fixture")
                        ImageFetchResult(Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).asImage(), false, DataSource.NETWORK)
                    }
                }
            })
        }
        .build()
}
