package id.bluesic;

/** Pure playback decisions, shared by the Android service and the JVM smoke tests. */
final class PlaybackPolicy {
  private PlaybackPolicy() {}

  // Owned by the service looper. Never persist temporary playback URLs.
  static final class Links {
    private final java.util.LinkedHashMap<String,String> urls = new java.util.LinkedHashMap<>();
    private final java.util.Map<String,Long> deadlines = new java.util.HashMap<>();
    String get(String key, long now) {
      Long end = deadlines.get(key);
      if (end == null || now >= end) { remove(key); return null; }
      return urls.get(key);
    }
    void remove(String key) { deadlines.remove(key); urls.remove(key); }
    void put(String key, String url, long now) {
      remove(key);
      if (url == null || !url.startsWith("https://")) return;
      long end = now + 300000L;
      java.util.regex.Matcher expiry = java.util.regex.Pattern.compile("[?&]expire=([^&#]*)").matcher(url);
      if (expiry.find()) {
        try {
          long seconds = Long.parseLong(expiry.group(1));
          if (seconds <= now / 1000 + 60 || seconds > Long.MAX_VALUE / 1000) return;
          end = Math.min(end, seconds * 1000 - 60000);
        } catch (NumberFormatException malformed) { return; }
      }
      if (urls.size() >= 6) remove(urls.keySet().iterator().next());
      urls.put(key,url);
      deadlines.put(key,end);
    }
  }

  static int scalePosition(int value, int range, int target) {
    if (range <= 0 || target <= 0 || value <= 0) return 0;
    return (int) ((long) Math.min(value, range) * target / range);
  }

  // All queue transitions happen on the main looper. Only the newest target survives.
  static final class Scrub {
    int target = -1, sent = -1;
    void request(int ms) { target = Math.max(0,ms); }
    int begin() {
      if (sent >= 0 || target < 0) return -1;
      sent = target;
      return sent;
    }
    boolean complete() {
      if (sent < 0) return false;
      boolean current = sent == target;
      sent = -1;
      if (current) target = -1;
      return current;
    }
    void clear() { target = sent = -1; }
  }

  private static final java.util.regex.Pattern FORMAT =
      java.util.regex.Pattern.compile("[?&]itag=([0-9]+)(?:&|$)");

  static int sourceRank(String failed, String candidate, boolean m4a, boolean automatic) {
    if (failed.isEmpty()) return automatic && m4a ? 1 : 0;
    if (failed.equals(candidate)) return 0;
    java.util.regex.Matcher old = FORMAT.matcher(failed), next = FORMAT.matcher(candidate);
    boolean different = old.find() && next.find() && !old.group(1).equals(next.group(1));
    return 1 + (different ? 2 : 0) + (m4a ? 1 : 0);
  }

  static int retryDelay(int attempt) {
    if (attempt < 0 || attempt >= 1) return -1;
    return 750;
  }

  static boolean resumeOnLaunch(boolean wasPlaying, long age, int position,
      boolean neededHeadphones, boolean connected) {
    return wasPlaying && age >= 0 && age < 12 * 3600000L && position > 0
        && (!neededHeadphones || connected);
  }

  static int resumeTarget(int saved, int length) {
    if (saved <= 0 || (length > 0 && saved >= length-1500)) return 0;
    return saved;
  }

  static boolean progressed(int start, int now) {
    return now > start && now - start >= 15000;
  }

  static float sleepGain(long deadline, long now) {
    if (deadline <= 0) return 1f;
    return Math.max(0f, Math.min(1f, (deadline-now)/30000f));
  }

  static boolean prefer(int candidate, int current, boolean automatic) {
    if (candidate <= 0) return false;
    if (current <= 0) return true;
    if (!automatic) return candidate > current;
    return Math.abs(kbps(candidate) - 160) < Math.abs(kbps(current) - 160);
  }

  private static int kbps(int rate) { return rate >= 10000 ? rate / 1000 : rate; }
}
