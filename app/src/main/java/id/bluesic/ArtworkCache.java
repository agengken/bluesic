package id.bluesic;

import android.graphics.Bitmap;
import android.os.SystemClock;
import android.util.LruCache;
import java.util.HashMap;

/** RAM only. Dropping an entry never recycles bitmaps still displayed or touches audio files. */
final class ArtworkCache {
  private final HashMap<String,Long> touched = new HashMap<>();
  private final LruCache<String,Bitmap> entries;
  private long nextCheck;

  ArtworkCache(int megabytes) {
    entries = new LruCache<String,Bitmap>(megabytes * 1024 * 1024) {
      @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
      @Override protected void entryRemoved(boolean evicted, String key, Bitmap old, Bitmap replacement) {
        if (replacement == null) touched.remove(key);
      }
    };
  }

  private void expire(long now) {
    if (now < nextCheck) return;
    nextCheck = now + 60000;
    for (String key : touched.keySet().toArray(new String[0]))
      if (now - touched.get(key) >= 15 * 60000L) entries.remove(key);
  }

  synchronized Bitmap get(String key) {
    long now = SystemClock.elapsedRealtime();
    expire(now);
    Bitmap value = entries.get(key);
    if (value != null) touched.put(key, now);
    return value;
  }

  synchronized void put(String key, Bitmap value) {
    long now = SystemClock.elapsedRealtime();
    expire(now);
    touched.put(key, now);
    entries.put(key,value);
  }

  synchronized void trim(boolean lowMemory) {
    entries.trimToSize(lowMemory ? 0 : entries.maxSize()/4);
  }
}

final class ArtworkSize {
  private static final java.util.regex.Pattern SIZE =
      java.util.regex.Pattern.compile("=w([0-9]{1,5})-h([0-9]{1,5})(?![0-9])");
  static String url(String source,int edge) {
    java.util.regex.Matcher m = SIZE.matcher(source);
    if (edge <= 0 || !m.find()) return source;
    int w=Integer.parseInt(m.group(1)), h=Integer.parseInt(m.group(2));
    if (w==0 || h==0) return source;
    float scale=edge/(float)Math.max(w,h);
    return m.replaceFirst("=w"+Math.max(1,Math.round(w*scale))+"-h"+Math.max(1,Math.round(h*scale)));
  }
}
