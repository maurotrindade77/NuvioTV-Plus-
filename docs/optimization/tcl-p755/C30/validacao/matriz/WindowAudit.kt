package com.nuvio.tv.ui.screens.player
import android.net.Uri
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.*
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import java.io.File
import org.junit.Test

// Exercise the packaged JVM decisions. No app changes, no mock player, no network.
class WindowAudit {
    // Invoke the production decision with B's real fixture default on C30.
    // C29 exposes only destination(requested, playlist).
    private fun HlsSourceHandoff.choose(x: Long, n: HlsMediaPlaylist, default: Long): Long? {
        val api = HlsSourceHandoff::class.java.methods.firstOrNull { it.name=="decide" }
        if (api == null) {
            check(File(".").canonicalFile.name == "C29")
            return destination(x,n)
        }
        check(File(".").canonicalFile.name == "C30")
        val result = api.invoke(this,x,n,default)
        return result.javaClass.getMethod("getTarget").invoke(result) as Long?
    }

    val fixture=PlaybackRedirectTest()
    val dir=File(System.getenv("MEDIA"))
    private fun manifest(first:Int, count:Int, step:Int, url:String, stamp:String=""):HlsManifest {
        val base="https://test.invalid/$url.m3u8"
        val body=buildString {
            append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:${step*3}\n#EXT-X-MEDIA-SEQUENCE:${first/step}\n")
            if (stamp.isNotEmpty()) append("#EXT-X-PROGRAM-DATE-TIME:2026-12-21T00:$stamp"+"Z\n")
            repeat(count) { append("#EXTINF:${if(step==5)"15.015" else "3.003"},\nhttps://test.invalid/s/$step/${first+step*it}.ts\n") }
        }
        val list=HlsPlaylistParser().parse(Uri.parse(base),body.byteInputStream()) as HlsMediaPlaylist
        val master=HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(base)
        return HlsManifest::class.java.declaredConstructors.single().apply { isAccessible=true }.newInstance(master,list) as HlsManifest
    }
    private val ctor=HlsSourceHandoff::class.java.declaredConstructors.single{it.parameterCount==5}.apply{isAccessible=true}
    private fun handoff(x:Long, a:HlsManifest, d:Boolean, default:Long, overlap:HlsLiveOverlap?=null): HlsSourceHandoff {
        val follows=HlsSourceHandoff.followsLive(x,default,a.mediaPlaylist.targetDurationUs,d)
        return ctor.newInstance(x,a.mediaPlaylist,follows,d,if(d) overlap?.capture(a,x) else null) as HlsSourceHandoff
    }
    private fun bytes(i:Int)=File(dir,"%05d.ts".format(java.util.Locale.ROOT,i)).readBytes()
    private fun load(o:HlsLiveOverlap,step:Int,i:Int,variant:Int=0) {
        val body=(i until i+step).map {bytes(it)}.reduce {x,y->x+y}
        if(variant==1)body[body.size/2]=(body[body.size/2].toInt() xor 1).toByte()
        val r=o.begin("https://test.invalid/s/$step/$i.ts",body.size.toLong())?:return
        val limit=body.size-(if(variant==2)188 else 0)
        var k=0
        while(k<limit){val len=minOf(16384,limit-k);r.read(body,k,len);k+=len}
        r.closed()
    }
    @Test fun matrix(){
        fixture.installUriFixture()
        try {
            val a=manifest(52,20,1,"a")
            val b=manifest(20,10,5,"b")
            val out=File("matrix.csv")
            out.writeText("case,requested_ms,verified_ms,destination_ms,default_if_null_ms,expected_scene_ms,tail_ms,tail_passes\n")
            fun row(name:String,h:HlsSourceHandoff,x:Long,n:HlsManifest,default:Long,goal:Long) {
                val dst=h.choose(x,n.mediaPlaylist,default)
                val early=h.verified(x,n.mediaPlaylist)
                val tail=n.mediaPlaylist.durationUs/1000-goal
                out.appendText(listOf(name,x,early,dst,default,goal,tail,HlsLiveOverlap.safeTail(n.mediaPlaylist,goal*1000)).joinToString(",")+"\n")
            }
            for(x in listOf(51135L,48051L,48050L,41000L)) {
                row("live$x",handoff(x,a,false,51051),x,b,105105,x+96096)
            }
            row("same_uri",handoff(51135,a,false,51051),51135,manifest(44,30,1,"c"),81081,75159)
            row("same_uri_outside",handoff(51135,a,false,51051),51135,manifest(50,18,1,"c"),45045,57141)
            row("same_uri_small_tail",handoff(51135,a,false,51051),51135,manifest(52,19,1,"c"),48048,51135)
            row("reverse_live",handoff(105105,b,false,105105),105105,a,51051,9009)
            row("reverse_seek_flag",handoff(105105,b,true,105105),105105,a,51051,9009)
            row("reverse_delay",handoff(111000,b,true,105105),111000,a,51051,14904)
            row("reverse_impossible",handoff(70000,b,true,105105),70000,a,51051,-26096)
            row("equal_different",handoff(51135,a,false,51051),51135,manifest(50,4,5,"b"),15015,57141)
            row("unrelated_delay",handoff(18000,a,true,51051),18000,b,105105,114096)
            for (variant in 0..2) {
                val from=HlsLiveOverlap()
                from.applied(a);from.timeShifted()
                for(i in 52..71)load(from,1,i)
                val h=handoff(18000,a,true,51051,from)
                val to=HlsLiveOverlap()
                to.applied(b);to.expect(h.proof)
                load(to,5,55,variant)
                row("bytes$variant",h,18000,b,105105,114096)
            }
            val near=HlsLiveOverlap()
            near.applied(a);near.timeShifted()
            for(i in 52..71)load(near,1,i)
            val h=handoff(51135,a,true,51051,near)
            val to=HlsLiveOverlap()
            to.applied(b);to.expect(h.proof);load(to,5,65)
            row("near_full_bytes",h,51135,b,105105,147231)
            val outSteps=File("steps.csv")
            outSteps.writeText("is_deliberate,requested_ms,follows_live,verified_ms,destination_ms,actual_if_default_ms,reference_ms\n")
            val data=StringBuilder()
            for (d in listOf(false,true)) for (x in 1L..60059L step 20) {
                val h=handoff(x,a,d,51051)
                val value=h.choose(x,b.mediaPlaylist,105105)
                data.append(listOf(d,x,HlsSourceHandoff.followsLive(x,51051,3000000,d),
                    h.verified(x,b.mediaPlaylist),value,value?:105105L,96096L+x).joinToString(",")).append("\n")
            }
            outSteps.appendText(data.toString())
            val incident=PlaybackRecoveryIncident(PlaybackHttpPolicy(PlaybackHttpMode.ALLOW),
                RenewalResume(null,false),"https://test.invalid/live.m3u8",
                PlaybackRecoveryFailure("test",RejectedMediaResource.SEGMENT,404,true,false,true))
            val waits=(1..5).map { val t=incident.delayMs(1L);check(incident.nextAttempt()==it);t }
            check(waits==listOf(2000L,5000L,15000L,30000L,60000L))
            incident.deferForServer(1000,90000)
            check(incident.delayMs(1500)==89500L)
            println("waits=$waits deadline=${incident.delayMs(1500)}")
            for (x in listOf(0L,1,99,300,1800,2049,2050,2600,4100,4200)) {
                val start=HlsProofStart()
                start.watch()
                check(start.defer(0))
                check(start.defer(x)==(x<2050L))
            }
            val start=HlsProofStart()
            val t=checkNotNull(start.watch())
            for(i in 0L..4){t.bytes+=65536;check(start.defer(i*1000))}
            check(!start.defer(4200));check(!start.defer(4201))
        } finally {fixture.removeUriFixture()}
    }
}
