package id.bluesic;

/** Pure playback decisions, shared by the Android service and the JVM smoke tests. */
final class PlaybackPolicy {
  private PlaybackPolicy() {}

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
