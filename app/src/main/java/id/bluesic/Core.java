package id.bluesic;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** One JNI boundary for the Activity, service and widget. No WebView bridge. */
final class Core {
  static {
    System.loadLibrary("bluesic");
  }

  private static SharedPreferences prefs;
  private static Context app;
  static String profile() { return YtAccount.prefs(app).getString("profile",""); }
  static SharedPreferences settings(String key) {
    String id=profile();
    return app.getSharedPreferences(id.isEmpty()?key:key+"."+id,0);
  }
  static volatile long collectionRevision;

  static native String scanQr(byte[] gray, int w, int h);

  static native boolean cutout(int[] pixels, int w, int h);

  private static native String call(String request);

  static synchronized void init(Context ctx) {
    if (prefs != null) return;
    app = ctx.getApplicationContext();
    prefs = ctx.getApplicationContext().getSharedPreferences("player", 0);
    run("init", "data", prefs.getString("state", "{}"));
    YtAccount.restore(ctx);
  }

  static JSONObject obj(Object... fields) {
    JSONObject data = new JSONObject();
    try {
      for (int i = 0; i + 1 < fields.length; i += 2) data.put((String) fields[i], fields[i + 1]);
    } catch (JSONException ex) {
      throw new IllegalArgumentException(ex);
    }
    return data;
  }

  static JSONObject run(String op, Object... args) {
    long now = System.currentTimeMillis();
    JSONObject input = obj(args);
    try {
      input.put("op", op).put("day", (now + TimeZone.getDefault().getOffset(now)) / 86400000L);
      if (op.equals("heard") || op.equals("elapsed") || op.equals("browse")
          || op.equals("play") || op.equals("extendFlow")) {
        java.util.Calendar date = java.util.Calendar.getInstance();
        input.put("now", now).put("hour", date.get(java.util.Calendar.HOUR_OF_DAY))
            .put("period", date.get(java.util.Calendar.YEAR)*100 + date.get(java.util.Calendar.MONTH)+1);
      }
      String result = call(input.toString());
      return new JSONObject(result == null ? "{}" : result);
    } catch (JSONException ex) {
      return obj("error", "Respons tidak terbaca.");
    }
  }

  // One writer preserves order and coalesces bursts of changes during account imports.
  private static final java.util.concurrent.ExecutorService WRITER =
      java.util.concurrent.Executors.newSingleThreadExecutor();
  private static final java.util.concurrent.atomic.AtomicBoolean queued =
      new java.util.concurrent.atomic.AtomicBoolean();

  private static void saveSoon() {
    if (!queued.compareAndSet(false,true)) return;
    WRITER.execute(() -> {
      queued.set(false);
      String data = run("save").optString("data");
      if (!data.isEmpty() && !data.equals(prefs.getString("state","")))
        prefs.edit().putString("state",data).apply();
    });
  }

  static synchronized JSONObject change(String op, Object... args) {
    JSONObject result = run(op, args);
    saveSoon();
    if (op.equals("syncImport") || op.equals("bindPlaylist") || op.equals("collection"))
      collectionRevision++;
    if (!result.has("error")) {
      switch (op) {
        case "like": case "add": case "create": case "rename": case "matchLocal":
          YtAccount.changed();
          break;
      }
    }
    return result;
  }

  static JSONObject state() {
    return run("state");
  }

  static String id(JSONObject song) {
    return song == null ? "" : song.optString("id");
  }

  static boolean video(JSONObject song) {
    return id(song).startsWith("yt:");
  }

  static String time(long ms) {
    long s = Math.max(0, ms / 1000);
    return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60);
  }

  static String detail(JSONObject song) {
    return (song.optBoolean("offline") ? "Offline  ·  " : video(song) ? "Tautan  ·  " : "")
        + song.optString("artist")
        + (song.optLong("ms") > 0 ? "  ·  " + time(song.optLong("ms")) : "");
  }

  static String lyricsKey(String id) {
    String account=profile();
    return "lyric:" + (account.isEmpty()?"":account+":") + id;
  }

  static boolean hasLyrics(String id) {
    return prefs.contains(lyricsKey(id));
  }

  static void putLyrics(String id, String data) {
    prefs.edit().putString(lyricsKey(id), data).apply();
  }

  static JSONArray loadLyrics(String id) {
    return run("loadLrc", "data", prefs.getString(lyricsKey(id), "")).optJSONArray("lines");
  }
}
