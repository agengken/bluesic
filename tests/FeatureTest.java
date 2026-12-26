package id.bluesic;

import java.net.InetAddress;
import java.util.*;
import java.util.concurrent.*;

public class FeatureTest {
  public static void main(String[] args) throws Exception {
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
