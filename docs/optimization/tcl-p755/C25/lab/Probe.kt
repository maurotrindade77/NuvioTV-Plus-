package androidx.media3.exoplayer.hls
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.MediaSourceEventListener
import androidx.media3.exoplayer.source.chunk.Chunk
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.Loader
import io.mockk.*
import java.io.IOException
import org.objenesis.ObjenesisStd

// Call the real AAR method on a fixture. No Loader thread, codec or Android UI.
internal class Probe(val policy: LoadErrorHandlingPolicy) {
    private val selector = mockk<ExoTrackSelection>()
    private val source = mockk<HlsChunkSource>()
    private val callback = mockk<HlsSampleStreamWrapper.Callback>(relaxed = true)
    private val events = mockk<MediaSourceEventListener.EventDispatcher>(relaxed = true)
    private val bare = ObjenesisStd()
    private val chunk = mockk<HlsMediaChunk>()
    private var published = true
    private var tracks = 1
    private var exclude = false
    private var uri: android.net.Uri? = null
    init {
        every { source.trackSelection } returns selector
        every { selector.length() } answers { tracks }
        every { selector.isTrackExcluded(any(),any()) } returns false
        every { source.maybeExcludeTrack(any(),any()) } answers { exclude }
        every { chunk.isPublished } answers { published }
        every { chunk.bytesLoaded() } returns 0L
        every { chunk.uri } answers { uri!! }
        every { chunk.responseHeaders } returns emptyMap()
    }
    fun action(spec: DataSpec, error: IOException, task: Long, count: Int, alternatives: Int=0, isPublished: Boolean=true): String {
        val w = bare.newInstance(HlsSampleStreamWrapper::class.java)
        fun inject(obj: Any, name: String, value: Any, cls: Class<*>) {
            cls.getDeclaredField(name).also { it.isAccessible = true }.set(obj,value)
        }
        fun set(name:String,value:Any) = inject(w,name,value,HlsSampleStreamWrapper::class.java)
        published = isPublished
        tracks = 1+alternatives
        exclude = alternatives>0
        uri = spec.uri
        inject(chunk,"dataSpec",spec,Chunk::class.java)
        inject(chunk,"type",C.DATA_TYPE_MEDIA,Chunk::class.java)
        inject(chunk,"loadTaskId",task,Chunk::class.java)
        set("callback",callback)
        set("chunkSource",source)
        set("mediaChunks",arrayListOf(chunk))
        set("prepared",true)
        set("trackType",C.TRACK_TYPE_VIDEO)
        set("loadErrorHandlingPolicy",policy)
        set("mediaSourceEventDispatcher",events)
        val a=w.onLoadError(chunk, 100L, 10L, error, count)
        return when {
            a===Loader.DONT_RETRY_FATAL -> "fatal_carga"
            a===Loader.DONT_RETRY -> "excluir"
            a===Loader.RETRY -> "nativo"
            a.isRetry -> "repetir"
            else -> error("unknown")
        }
    }
}
