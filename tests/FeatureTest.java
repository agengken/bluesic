package id.bluesic;

import java.net.InetAddress;
import java.util.*;
import java.util.concurrent.*;

public class FeatureTest {
  public static void main(String[] args) throws Exception {
    if (!PlaybackPolicy.resumeOnLaunch(true,6000,40000,false,false)
        || !PlaybackPolicy.resumeOnLaunch(true,6000,40000,true,true)
        || PlaybackPolicy.resumeOnLaunch(true,6000,40000,true,false)
        || PlaybackPolicy.resumeOnLaunch(false,6000,40000,false,false)
        || PlaybackPolicy.resumeOnLaunch(true,43200000,40000,false,false)
        || PlaybackPolicy.resumeOnLaunch(true,-1,40000,false,false)
        || PlaybackPolicy.resumeOnLaunch(true,6000,0,false,false))
      throw new AssertionError("Interrupted playback versus deliberate pause");
    int[] backoff = {1000,2000,4000,8000,15000,-1};
    for (int i=0;i<backoff.length;i++)
      if (PlaybackPolicy.retryDelay(i)!=backoff[i]) throw new AssertionError("Reconnect delay");
    if (!PlaybackPolicy.lowData(true,2,false) || !PlaybackPolicy.lowData(false,0,true)
        || !PlaybackPolicy.lowData(false,1,false) || PlaybackPolicy.lowData(false,2,true))
      throw new AssertionError("Streaming data policy");
    System.out.println("Resume guard, reconnect limits and data saver OK");
    if (PlaybackPolicy.scalePosition(116000,400000,10000) != 2900
        || PlaybackPolicy.scalePosition(2900,10000,400000) != 116000
        || PlaybackPolicy.scalePosition(9000,10000,7200000) != 6480000
        || PlaybackPolicy.scalePosition(1,0,10000) != 0
        || PlaybackPolicy.scalePosition(-1,400000,10000) != 0
        || PlaybackPolicy.scalePosition(450000,400000,10000) != 10000)
      throw new AssertionError("Seek scale");
    for (int max : new int[]{1000,10000}) {
      int prev = 0;
      for (int tick = 0; tick <= max; tick++) {
        int pos = PlaybackPolicy.scalePosition(tick, max, 400000);
        if (pos < prev || PlaybackPolicy.scalePosition(pos,400000,max) != tick)
          throw new AssertionError("Seek position drift");
        prev = pos;
      }
    }
    System.out.println("Wave and standard seek positions OK");
    if (PlaybackPolicy.sleepGain(0,1000)!=1f || PlaybackPolicy.sleepGain(60000,1000)!=1f
        || PlaybackPolicy.sleepGain(60000,45000)!=.5f || PlaybackPolicy.sleepGain(60000,60001)!=0f)
      throw new AssertionError("Sleep fade");
    if (!PlaybackPolicy.prefer(80000,128000,true) || PlaybackPolicy.prefer(48,80,true)
        || !PlaybackPolicy.prefer(160,80,false) || PlaybackPolicy.prefer(-1,128,true))
      throw new AssertionError("Audio quality");
    System.out.println("Sleep fade and quality selection OK");
    Map<String,String> result = LyricTranslation.translate(Arrays.asList("one", "two", "one"),
        s -> s.toUpperCase(Locale.ROOT));
    if (result.size() != 2 || !"TWO".equals(result.get("two"))) throw new AssertionError();
    try {
      LyricTranslation.translate(Arrays.asList("one","two"), s -> "one");
      throw new AssertionError("Misaligned rows");
    } catch (java.io.IOException expected) {}
    List<String> lines = new ArrayList<>();
    for (int i = 0; i < 55; i++) lines.add("test " + i);
    if (LyricTranslation.translate(lines, s -> s).size() != 55) throw new AssertionError();
    System.out.println("Translation batching, duplicate rows and alignment OK");

    InetAddress ip = InetAddress.getByName("127.0.0.1");
    try (RoomLink host = new RoomLink(ip, null, 8);
         RoomLink first = new RoomLink(ip, "Invite\n" + host.invite(), 8);
         RoomLink second = new RoomLink(ip, host.invite(), 8)) {
      ExecutorService pool = Executors.newSingleThreadExecutor();
      Future<?> server = pool.submit(() -> {
        try { host.serve(); } catch (Exception e) {
          if (!host.closed) throw new AssertionError(e);
        }
      });
      try {
        for (String state : Arrays.asList("play A", "seek 12000", "pause", "play B")) {
          host.snapshot = state;
          if (!state.equals(first.poll()) || !state.equals(second.poll())) throw new AssertionError();
        }
        System.out.println("Two guests received all four room snapshots");
      } finally {
        host.close();
        pool.shutdown();
        server.get(3, TimeUnit.SECONDS);
      }
    }
  }
}
