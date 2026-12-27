package id.bluesic;

import org.json.JSONObject;
import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.UriPermission;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Size;
import android.util.LruCache;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

final class MediaFiles {
  static final String AUDIO_PERMISSION =
      Build.VERSION.SDK_INT >= 33
          ? Manifest.permission.READ_MEDIA_AUDIO
          : Manifest.permission.READ_EXTERNAL_STORAGE;
  static final ExecutorService DISK = Executors.newSingleThreadExecutor();
  static final ExecutorService NETWORK = Executors.newFixedThreadPool(3);
  static final ExecutorService COVERS = Executors.newFixedThreadPool(2);
  static final LruCache<String, Bitmap> cache =
      new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        protected int sizeOf(String key, Bitmap value) {
          return value.getByteCount();
        }
      };
  static final Set<String> noCover = Collections.synchronizedSet(new HashSet<>());

  static boolean allowed(Context c) {
    return c.checkSelfPermission(AUDIO_PERMISSION) == PackageManager.PERMISSION_GRANTED;
  }

  static String clean(String s, String fallback) {
    return s == null || s.trim().isEmpty() || s.equals("<unknown>") ? fallback : s.trim();
  }

  private static JSONObject item(Uri uri, String title, String artist, String album, long length) {
    return Core.obj(
        "id",
        uri.toString(),
        "title",
        clean(title, "Tanpa judul"),
        "artist",
        clean(artist, "Artis tak dikenal"),
        "album",
        clean(album, ""),
        "ms",
        Math.max(0L, length));
  }

  static JSONArray scan(Context ctx) {
    JSONArray items = new JSONArray();
    ContentResolver cr = ctx.getContentResolver();
    Set<String> duplicate = new HashSet<>();
    if (allowed(ctx)) {
      Uri table = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
      String[] columns = {"_id", "title", "artist", "album", "duration", "_display_name"};
      try (Cursor cur =
          cr.query(table, columns, "(duration >= 8000 OR is_music != 0)", null, null)) {
        if (cur != null)
          while (cur.moveToNext()) {
            Uri uri = ContentUris.withAppendedId(table, cur.getLong(0));
            String title = clean(cur.getString(1), cur.getString(5));
            JSONObject t = item(uri, title, cur.getString(2), cur.getString(3), cur.getLong(4));
            try {
              t.put("origin", cur.getString(5));
            } catch (JSONException ignored) {
            }
            items.put(t);
            duplicate.add(title + "|" + cur.getLong(4));
          }
      } catch (RuntimeException ignored) {
      }
    }
    for (UriPermission p : cr.getPersistedUriPermissions()) {
      if (!p.isReadPermission()) continue;
      Uri uri = p.getUri();
      MediaMetadataRetriever r = new MediaMetadataRetriever();
      try {
        r.setDataSource(ctx, uri);
        String title = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
        if (!"yes".equals(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
            && "yes".equals(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)))
          continue;
        String filename = "";
        try (Cursor c = cr.query(uri, new String[] {"_display_name"}, null, null, null)) {
          if (c != null && c.moveToFirst()) filename = c.getString(0).replaceFirst("\\.[^.]*$", "");
        }
        title = clean(title, filename);
        String artist = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
        String album = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
        long ms =
            Long.parseLong(
                clean(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION), "0"));
        if (duplicate.add(title + "|" + ms))
          items.put(item(uri, title, artist, album, ms).put("origin", filename));
      } catch (Exception ignored) {
      } finally {
        try {
          r.release();
        } catch (Exception ignored) {
        }
      }
    }
    noCover.clear();
    return items;
  }

  static byte[] read(InputStream in, int max) throws IOException {
    try (InputStream is = in;
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      if (in == null) throw new IOException();
      byte[] b = new byte[8192];
      int n;
      while ((n = is.read(b)) != -1) {
        if (out.size() + n > max) throw new IOException("Data terlalu besar");
        out.write(b, 0, n);
      }
      return out.toByteArray();
    }
  }

  static byte[] get(String url, int max) throws IOException {
    URL next = new URL(url);
    for (int attempt = 0; attempt < 3; attempt++) {
      HttpsURLConnection c = (HttpsURLConnection) next.openConnection();
      c.setConnectTimeout(7500);
      c.setReadTimeout(9500);
      c.setInstanceFollowRedirects(false);
      c.setRequestProperty("User-Agent", "Bluesic/3.1 (id.bluesic)");
      c.setRequestProperty("Accept-Language", "id-ID,id;q=0.9,en;q=0.5");
      try {
        int status = c.getResponseCode();
        if (status == 200) return read(c.getInputStream(), max);
        String location = c.getHeaderField("Location");
        if (status < 300 || status > 399 || location == null)
          throw new IOException("HTTP " + status);
        URL target = new URL(next, location);
        if (!"https".equals(target.getProtocol())
            || target.getUserInfo() != null
            || (target.getPort() != -1 && target.getPort() != 443))
          throw new IOException("Redirect");
        if (!target.getHost().equals(next.getHost())) throw new IOException("Redirect");
        next = target;
      } finally {
        c.disconnect();
      }
    }
    throw new IOException("Terlalu banyak pengalihan");
  }

  static String text(String url, int max) throws IOException {
    return new String(get(url, max), StandardCharsets.UTF_8);
  }

  static Bitmap image(byte[] b) {
    if (b == null || b.length == 0) return null;
    BitmapFactory.Options o = new BitmapFactory.Options();
    o.inJustDecodeBounds = true;
    BitmapFactory.decodeByteArray(b, 0, b.length, o);
    o.inSampleSize = 1;
    while (Math.max(o.outHeight, o.outWidth) / o.inSampleSize > 768) o.inSampleSize *= 2;
    o.inJustDecodeBounds = false;
    return BitmapFactory.decodeByteArray(b, 0, b.length, o);
  }

  static Bitmap cover(Context c, String id) {
    Bitmap b = cache.get(id);
    if (b != null || noCover.contains(id)) return b;
    if (id.startsWith("ytm:")) {
      JSONObject track = Core.run("get", "id", id).optJSONObject("track");
      String url = track == null ? "" : track.optString("cover");
      if (!url.isEmpty()) b = YouTube.picture(url);
      if (b != null) cache.put(id, b);
      return b;
    }
    if (id.startsWith("content://")) {
      Uri uri = Uri.parse(id);
      if (Build.VERSION.SDK_INT >= 29)
        try {
          b = c.getContentResolver().loadThumbnail(uri, new Size(512, 512), null);
          if (b != null && b.getConfig() == Bitmap.Config.HARDWARE)
            b = b.copy(Bitmap.Config.ARGB_8888, false);
        } catch (Exception ignored) {
        }
      if (b == null) {
        MediaMetadataRetriever mm = new MediaMetadataRetriever();
        try {
          mm.setDataSource(c, uri);
          b = image(mm.getEmbeddedPicture());
        } catch (Exception ignored) {
        } finally {
          try {
            mm.release();
          } catch (Exception ignored) {
          }
        }
      }
    }
    if (b != null) cache.put(id, b);
    else if (!id.startsWith("yt:")) noCover.add(id);
    return b;
  }

  static JSONArray titles(String query, int provider) throws IOException {
    String q = Uri.encode(query);
    String url =
        provider == 1
            ? "https://itunes.apple.com/search?term="
                + q
                + "&country=id&media=music&entity=song&limit=20"
            : "https://api.deezer.com/search?q=" + q + "&limit=20";
    JSONObject parsed = Core.run("titles", "q", query, "data", text(url, 1000000));
    if (!parsed.has("items")) throw new IOException();
    return parsed.optJSONArray("items");
  }

  static JSONArray online(String query) throws IOException {
    String url =
        "https://api.openverse.org/v1/audio/?q="
            + Uri.encode(query)
            + "&license=cc0,pdm&length=medium,long&page_size=20";
    return Core.run("catalog", "data", text(url, 2500000)).optJSONArray("items");
  }

  static JSONArray versions(JSONObject song) throws Exception {
    String artist = song.optString("artist");
    String title = song.optString("title").replaceAll("\\s*\\([^)]*\\)|\\s*\\[[^]]*\\]", "").trim();
    String q = title + (artist.equals("Artis tak dikenal") ? "" : " " + artist);
    return versions(q);
  }

  static JSONArray versions(String q) throws Exception {
    String response = text("https://lrclib.net/api/search?q=" + Uri.encode(q), 2500000);
    return new JSONArray(response);
  }

  // Only request the public lyrics tab for this video, without account credentials.
  static String youtubeLyrics(String id, java.util.function.BooleanSupplier current) throws Exception {
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("[?&]v=([a-zA-Z0-9_-]{11})(?:&|$)").matcher(id);
    if (!id.startsWith("ytm:") || !m.find()) return "";
    String tab = LyricSearch.tab(lyricsPage("next", "videoId", m.group(1)));
    if (tab.isEmpty() || !current.getAsBoolean()) return "";
    return LyricSearch.description(lyricsPage("browse", "browseId", tab));
  }

  private static JSONObject lyricsPage(String method, String key, String value) throws Exception {
    java.text.SimpleDateFormat date = new java.text.SimpleDateFormat("yyyyMMdd", Locale.US);
    date.setTimeZone(TimeZone.getTimeZone("UTC"));
    JSONObject client = Core.obj("clientName","WEB_REMIX","hl","id",
        "clientVersion","1."+date.format(new Date())+".01.00");
    JSONObject data = Core.obj(key,value,"context",Core.obj("client",client));
    String origin = "https://music.youtube.com";
    HttpsURLConnection c = (HttpsURLConnection) new URL(origin+"/youtubei/v1/"+method+"?prettyPrint=false").openConnection();
    try {
      c.setInstanceFollowRedirects(false);
      c.setConnectTimeout(3500);
      c.setReadTimeout(4500);
      c.setRequestMethod("POST");
      c.setRequestProperty("Content-Type","application/json");
      c.setRequestProperty("Origin",origin);
      c.setDoOutput(true);
      try (OutputStream out = c.getOutputStream()) {
        out.write(data.toString().getBytes(StandardCharsets.UTF_8));
      }
      if (c.getResponseCode()!=200) return new JSONObject();
      return new JSONObject(new String(read(c.getInputStream(),2500000),StandardCharsets.UTF_8));
    } finally {
      c.disconnect();
    }
  }
}
