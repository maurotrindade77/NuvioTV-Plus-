package com.nuvio.tv.ui.screens.player;

import androidx.media3.common.C;
import androidx.media3.common.Timeline;
import androidx.media3.exoplayer.LoadControl;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId;
import androidx.media3.exoplayer.upstream.DefaultAllocator;
import com.nuvio.tv.core.player.BitrateAwareLoadControl;
import java.util.*;

public class Reserva {
  static LoadControl.Parameters params(long pos,long ahead,boolean blocked) {
    return new LoadControl.Parameters(PlayerId.UNSET,Timeline.EMPTY,new MediaPeriodId("vod"),
      pos*1000,ahead*1000,1f,true,blocked,C.TIME_UNSET,C.TIME_UNSET);
  }
  static LoadControl byBytes(int restart) {
    return new androidx.media3.exoplayer.DefaultLoadControl.Builder()
      .setAllocator(new DefaultAllocator(true,C.DEFAULT_BUFFER_SEGMENT_SIZE,0,false))
      .setTargetBufferBytes(200*1024*1024)
      .setBufferDurationsMs(15000,45000,5000,restart)
      .setPrioritizeTimeOverSizeThresholds(false).setBackBuffer(0,true).build();
  }
  static boolean byTime;
  static void model(String name, int mode, int scenario, int duration) throws Exception {
    var m=new EnsaioHls.Meter();
    var estimate = new VodHlsEstimate(true);
    var meter = new EnsaioHls.Meter() {
      @Override public long getBitrateEstimate(){
        return mode==1 ? estimate.effective(m.rate) : Math.max(m.rate,25000000L);
      }
    };
    var s=new EnsaioHls.Selection(EnsaioHls.group(),mode==0 ? EnsaioHls.wrap(m,true) : meter);
    int load=0,started=0;
    LoadControl lc=byTime?new BitrateAwareLoadControl(15000,45000,5000,3000,true,0,true,200L*1024*1024,
      new DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE,0,false)):byBytes(3000);
    lc.onPrepared(PlayerId.UNSET);
    int pos=600000, ahead=15000, blockedMs=0, stops=0, part=0;
    boolean blocked=false;
    var used=new TreeMap<Integer,Integer>();
    for(int t=0;t<duration;t+=20){
      int speed=scenario==-1 ? (t<30000 ? 2 : 50) : scenario==0 ? ((t/30000)%2==0?30:8) : scenario;
      if(part==0 && lc.shouldContinueLoading(params(pos,ahead,blocked))){
        m.rate=speed*1000000L;
        int quality=mode==2?12:EnsaioHls.select(s,ahead);
        used.merge(quality,1,Integer::sum);
        part=quality*2000; started=t; load=part;
      }
      if(blocked) blockedMs+=20;
      else {pos+=20; ahead-=20;}
      if(part>0) {
        part-=speed*20;
        if(part<=0) {part=0; ahead+=2000;
          int elapsed=t+20-started;
          m.rate=load*1000000L/elapsed;
          if(mode==1)estimate.sample(t+20,elapsed,load*125L,m.rate,ahead);}
      }
      if(!blocked && ahead==0){stops++;blocked=true;}
      if(blocked && lc.shouldStartPlayback(params(pos,ahead,true))) blocked=false;
    }
    lc.onReleased(PlayerId.UNSET);
    if((scenario==30 || (mode==1 && scenario>=8)) && stops!=0) throw new AssertionError(name);
    System.out.printf(Locale.ROOT,"%s;%d;%d;%s;%d;%d;%d;%s%n",name,scenario,duration,byTime,stops,blockedMs,ahead,used);
  }
  public static void main(String ...args) throws Exception {
    System.out.println("modelo;Mbps (0=30/8 a cada 30s e -1=2 depois 50 aos 30s);duração ms;priorizar tempo;esperas;espera ms;reserva final ms;segmentos iniciados por taxa em Mbps");
    for(boolean priority:new boolean[]{true,false}) {
      byTime=priority;
      for(int duration:new int[]{90000,2700000})for(int v:new int[]{8,10,30,0,2,-1}){
        model("C49",0,v,duration);model("C50",1,v,duration);model("Fixo 12",2,v,duration);
      }
    }
  }
}
