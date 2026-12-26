package id.bluesic;

/** Pure playback decisions, shared by the Android service and the JVM smoke tests. */
final class PlaybackPolicy {
  private PlaybackPolicy() {}

  static int scalePosition(int value, int range, int target) {
    if (range <= 0 || target <= 0 || value <= 0) return 0;
    return (int) ((long) Math.min(value, range) * target / range);
  }

  static float sleepGain(long deadline, long now) {
    if (deadline <= 0) return 1f;
    return Math.max(0f, Math.min(1f, (deadline-now)/30000f));
  }

  static boolean prefer(int candidate, int current, boolean saver) {
    if (candidate <= 0) return false;
    if (current <= 0) return true;
    if (!saver) return candidate > current;
    return Math.abs(kbps(candidate) - 80) < Math.abs(kbps(current) - 80);
  }

  private static int kbps(int rate) { return rate >= 10000 ? rate / 1000 : rate; }
}
