package com.nuvio.tv.ui.screens.player;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.util.Clock;
import androidx.media3.exoplayer.source.chunk.MediaChunkIterator;
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection;
import androidx.media3.exoplayer.upstream.BandwidthMeter;
import java.util.*;

public class EnsaioHls {
  static class Selection extends AdaptiveTrackSelection {
    Selection(TrackGroup g, BandwidthMeter b) {
      super(g, new int[]{0,1,2,3}, 0, b, 2000,
        DEFAULT_MAX_DURATION_FOR_QUALITY_DECREASE_MS, DEFAULT_MIN_DURATION_TO_RETAIN_AFTER_DISCARD_MS,
        DEFAULT_MAX_WIDTH_TO_DISCARD,DEFAULT_MAX_HEIGHT_TO_DISCARD,DEFAULT_BANDWIDTH_FRACTION,
        DEFAULT_BUFFERED_FRACTION_TO_LIVE_EDGE_FOR_QUALITY_INCREASE, Collections.emptyList(), Clock.DEFAULT);
    }
  }
  static class Meter implements BandwidthMeter {
    long rate;
    public long getBitrateEstimate(){return rate;}
    public long getTimeToFirstByteEstimateUs(){return C.TIME_UNSET;}
    public androidx.media3.datasource.TransferListener getTransferListener(){return null;}
    public void addEventListener(android.os.Handler h, BandwidthMeter.EventListener e){}
    public void removeEventListener(BandwidthMeter.EventListener e){}
  }
  static BandwidthMeter wrap(Meter m, boolean enabled) throws Exception {
    var c=Class.forName("com.nuvio.tv.ui.screens.player.SafeBandwidthMeter")
        .getDeclaredConstructor(BandwidthMeter.class,boolean.class);
    c.setAccessible(true);
    return (BandwidthMeter)c.newInstance(m,enabled);
  }
  static TrackGroup group() {
    Format[] fs=new Format[4];
    int i=0;
    for(int bit:new int[]{1,3,6,12})
      fs[i++]=new Format.Builder().setSampleMimeType("video/avc").setAverageBitrate(bit*1000000).build();
    return new TrackGroup(fs);
  }
  static int select(Selection s,long ahead) {
    MediaChunkIterator[] it=new MediaChunkIterator[4];
    Arrays.fill(it,MediaChunkIterator.EMPTY);
    s.updateSelectedTrack(600000000L,ahead*1000L,C.TIME_UNSET,Collections.emptyList(),it);
    return s.getSelectedFormat().bitrate/1000000;
  }
  public static void main(String... args) throws Exception {
    var m=new Meter();
    var hls=wrap(m,true);
    var raw=wrap(m,false);
    var g=group();
    System.out.println("Mbps | estimativa | repasse HLS | repasse livre | escolha HLS | escolha livre");
    for (int speed:new int[]{2,5,8,10,15,20,30}) {
      m.rate=speed*1000000L;
      int a=select(new Selection(g,hls),5000),b=select(new Selection(g,raw),5000);
      System.out.printf(Locale.ROOT,"Mbps | %d | %d | %d | %d | %d%n",speed,hls.getBitrateEstimate()/1000000,raw.getBitrateEstimate()/1000000,a,b);
    }
    var high=new Selection(g,hls);
    var plain=new Selection(g,raw);
    for (int speed:new int[]{30,30,8,8,8,30}) {
      m.rate=speed*1000000L;
      System.out.printf("Mudança | %d | %d | %d%n",speed,select(high,5000),select(plain,5000));
    }
  }
}
