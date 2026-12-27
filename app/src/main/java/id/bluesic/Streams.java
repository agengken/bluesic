package id.bluesic;

import android.app.DownloadManager;
import android.content.*;
import android.database.Cursor;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Environment;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

final class Streams {
  static boolean valid(String url) {
    try {
      URI u = new URI(url);
      String h = u.getHost();
      if (!"https".equals(u.getScheme())
          || h == null
          || h.isEmpty()
          || u.getUserInfo() != null
          || u.getPort() != -1
          || u.getFragment() != null
          || url.length() > 2048) return false;
      h = h.toLowerCase(Locale.ROOT);
      for (String banned :
          new String[] {
            "youtube.com",
            "youtu.be",
            "music.apple.com",
            "spotify.com",
            "googlevideo.com",
            "youtube-nocookie.com"
          }) if (h.equals(banned) || h.endsWith("." + banned)) return false;
      return u.getPath() != null
          && u.getPath().toLowerCase(Locale.ROOT).matches(".*\\.(mp3|wav|ogg|m4a|flac|aac|opus)$");
    } catch (Exception e) {
      return false;
    }
  }

  static boolean web(String id) {
    return id.startsWith("https://");
  }

  static String key(String id) {
    return UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8)).toString();
  }

  static File file(Context ctx, String id) {
    File dir = ctx.getExternalFilesDir(Environment.DIRECTORY_MUSIC);
    return dir == null ? null : new File(dir, key(id) + ".audio");
  }

  static File cached(Context ctx, JSONObject s) {
    if (!s.optBoolean("offline")) return null;
    File f = file(ctx, Core.id(s));
    return f != null && f.length() > 0 ? f : null;
  }

  // The media framework requests byte offsets on its reader thread. Keep one
  // bounded window so seeking does not require downloading the preceding audio.
  static final class WindowSource extends android.media.MediaDataSource {
    private final java.net.URL url;
    private final byte[] data = new byte[256 * 1024];
    private long start = -1, length = -1;
    private int count;
    private volatile boolean closed;
    private volatile java.net.HttpURLConnection active;

    WindowSource(String address) throws IOException { url = new java.net.URL(address); }

    private void fetch(long at) throws IOException {
      java.net.HttpURLConnection c = (java.net.HttpURLConnection) url.openConnection();
      active = c;
      count = 0;
      try {
        if (closed) throw new IOException("Closed");
        c.setConnectTimeout(4000);
        c.setReadTimeout(5000);
        c.setRequestProperty("Accept-Encoding","identity");
        int window = length < 0 ? 32768 : data.length;
        c.setRequestProperty("Range","bytes=" + at + "-" + (at + window - 1));
        int code = c.getResponseCode();
        if (code != 206) throw new IOException("HTTP " + code);
        String header = c.getHeaderField("Content-Range");
        java.util.regex.Matcher range = java.util.regex.Pattern
            .compile("bytes ([0-9]+)-([0-9]+)/([0-9]+)").matcher(header == null ? "" : header);
        if (!range.matches() || Long.parseLong(range.group(1)) != at)
          throw new IOException("Invalid range");
        long end = Long.parseLong(range.group(2)), total = Long.parseLong(range.group(3));
        if (end < at || end >= total || end-at >= data.length || (length >= 0 && length != total))
          throw new IOException("Inconsistent range");
        int wanted = (int)(end-at+1);
        try (DataInputStream in = new DataInputStream(c.getInputStream())) {
          in.readFully(data,0,wanted);
        }
        length = total;
        start = at;
        count = wanted;
      } catch (NumberFormatException invalid) {
        throw new IOException("Invalid offset",invalid);
      } finally {
        active = null;
        c.disconnect();
      }
    }

    @Override public synchronized long getSize() throws IOException {
      if (closed) throw new IOException("Closed");
      if (length < 0) fetch(0);
      return length;
    }

    @Override public synchronized int readAt(long at, byte[] out, int offset, int size)
        throws IOException {
      if (closed || at < 0) throw new IOException("Invalid read");
      if (size == 0) return 0;
      if (at >= getSize()) return -1;
      if (at < start || at-start >= count) fetch(at);
      int index = (int)(at-start);
      int n = Math.min(count-index,size);
      System.arraycopy(data,index,out,offset,n);
      return n;
    }

    @Override public void close() {
      closed = true;
      java.net.HttpURLConnection c = active;
      if (c != null) c.disconnect();
    }
  }

  static void source(Context c, MediaPlayer p, JSONObject s) throws Exception {
    String id = Core.id(s);
    File saved = id.startsWith("ytm:") ? cached(c, s) : null;
    if (saved != null) {
      p.setDataSource(saved.getPath());
      return;
    }
    if (s.has("stream")) {
      if (id.startsWith("ytm:") && s.optBoolean("rangeRetry")) {
        WindowSource source = new WindowSource(s.getString("stream"));
        try {
          source.getSize();
          p.setDataSource(source);
          return;
        } catch (IOException unsupported) {
          source.close();
          // Servers without byte ranges still work with Android's URL reader.
        }
      }
      p.setDataSource(s.getString("stream"));
      return;
    }
    if (web(id)) {
      File f = cached(c, s);
      if (s.optBoolean("offline") && f == null) {
        Core.change("undownload", "id", id);
        throw new IOException("Salinan offline hilang");
      }
      if (f != null) {
        try (FileInputStream in = new FileInputStream(f)) {
          p.setDataSource(in.getFD());
        }
      } else p.setDataSource(id);
    } else if (id.startsWith("content://")) p.setDataSource(c, Uri.parse(id));
    else throw new IOException("Format");
  }

  static SharedPreferences pending(Context c) {
    return c.getSharedPreferences("downloads", 0);
  }

  static String save(Context c, JSONObject track) {
    String url = Core.id(track);
    if (!web(url)) return "Pilih audio online.";
    SharedPreferences sp = pending(c);
    String key = key(url);
    if (sp.contains(key)) return "Sedang diunduh. Lihat status di notifikasi.";
    try {
      File file = file(c, url);
      if (file == null) return "Penyimpanan belum siap.";
      if (file.exists() && !file.delete()) return "Gagal menyiapkan ruang unduhan.";
      DownloadManager.Request r =
          new DownloadManager.Request(Uri.parse(url))
              .setTitle(track.optString("title"))
              .setDescription("Bluesic • " + track.optString("artist"))
              .setVisibleInDownloadsUi(false)
              .setAllowedOverRoaming(false)
              .setDestinationInExternalFilesDir(c, Environment.DIRECTORY_MUSIC, file.getName())
              .setNotificationVisibility(
                  DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
      long task = c.getSystemService(DownloadManager.class).enqueue(r);
      sp.edit().putString(key, Core.obj("task", task, "song", track).toString()).apply();
      return "Mengunduh ke Koleksi › Unduhan";
    } catch (Exception e) {
      return "Unduhan gagal dimulai. Cek ruang penyimpanan dan Pengelola Unduhan.";
    }
  }

  static void forget(Context c, JSONObject track) {
    String url = Core.id(track);
    File f = file(c, url);
    if (f != null && f.exists() && !f.delete()) return;
    Core.change("undownload", "id", url);
  }

  static synchronized int refresh(Context ctx) {
    SharedPreferences sp = pending(ctx);
    DownloadManager dm = ctx.getSystemService(DownloadManager.class);
    int updates = 0;
    for (Map.Entry<String, ?> item : sp.getAll().entrySet())
      try {
        JSONObject rec = new JSONObject(item.getValue().toString());
        JSONObject t = rec.getJSONObject("song");
        String id = Core.id(t);
        try (Cursor cur =
            dm.query(new DownloadManager.Query().setFilterById(rec.getLong("task")))) {
          if (cur == null) continue;
          int status =
              cur.moveToFirst()
                  ? cur.getInt(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                  : DownloadManager.STATUS_FAILED;
          if (status != DownloadManager.STATUS_SUCCESSFUL
              && status != DownloadManager.STATUS_FAILED) continue;
          File f = file(ctx, id);
          String mime =
              status == DownloadManager.STATUS_SUCCESSFUL
                  ? cur.getString(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_MEDIA_TYPE))
                  : null;
          if (status == DownloadManager.STATUS_SUCCESSFUL
              && f != null
              && f.length() > 0
              && (mime == null
                  || mime.startsWith("audio/")
                  || mime.startsWith("application/octet-stream")
                  || mime.startsWith("application/ogg"))) {
            Core.change("download", "id", id, "track", t);
            updates++;
          } else {
            if (f != null) f.delete();
            updates = -999;
          }
          sp.edit().remove(item.getKey()).apply();
        }
      } catch (Exception ignored) {
      }
    return updates;
  }
}
