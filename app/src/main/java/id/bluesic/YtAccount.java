package id.bluesic;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.Toast;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.*;

/**
 * Sinkron favorit dan playlist dengan akun YouTube Music (API tidak resmi, cara yang dipakai
 * Metrolist/Auralys, GPL-3.0). Hanya menambah, tidak pernah menghapus.
 */
final class YtAccount {
  private static final String ORIGIN = "https://music.youtube.com";
  private static final java.util.concurrent.ExecutorService IO =
      java.util.concurrent.Executors.newSingleThreadExecutor();
  private static long last;

  static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences("ytm", 0);
  }

  /** Sekali saja saat aplikasi pertama dibuka. */
  static void first(Activity a) {
    if (prefs(a).getBoolean("asked", false) || prefs(a).contains("cookie")) return;
    prefs(a).edit().putBoolean("asked", true).apply();
    a.startActivity(new Intent(a, LoginActivity.class));
  }

  static void menu(Activity a, Runnable refresh) {
    if (!prefs(a).contains("cookie")) {
      a.startActivity(new Intent(a, LoginActivity.class));
      return;
    }
    new AlertDialog.Builder(a)
        .setTitle("Akun YouTube Music")
        .setItems(
            new String[] {"Sinkron sekarang (dua arah)", "Keluar"},
            (d, which) -> {
              if (which == 0) {
                prefs(a).edit().putBoolean("auto", true).apply();
                start(a, refresh, true);
              } else {
                prefs(a).edit().clear().putBoolean("asked", true).apply();
                android.webkit.CookieManager.getInstance().removeAllCookies(null);
              }
            })
        .show();
  }

  /** Otomatis saat aplikasi dibuka atau ditutup, setelah pernah sinkron sekali. */
  static void auto(Activity a, Runnable refresh) {
    if (!prefs(a).getBoolean("auto", false)) return;
    if (System.currentTimeMillis() - last < 120000) return;
    start(a, refresh, false);
  }

  private static void start(Activity a, Runnable refresh, boolean loud) {
    String cookie = prefs(a).getString("cookie", null);
    if (cookie == null) return;
    last = System.currentTimeMillis();
    Context c = a.getApplicationContext();
    if (loud) Toast.makeText(c, "Sinkron berjalan...", Toast.LENGTH_SHORT).show();
    IO.execute(
        () -> {
          String message;
          try {
            int failed = sync(cookie);
            message = failed == 0 ? "Sinkron selesai" : "Sinkron selesai, " + failed + " gagal";
          } catch (Exception e) {
            message = "Sinkron gagal: " + e.getMessage();
          }
          String text = message;
          a.runOnUiThread(
              () -> {
                if (loud) Toast.makeText(c, text, Toast.LENGTH_LONG).show();
                if (!a.isDestroyed()) refresh.run();
              });
        });
  }

  private static int sync(String cookie) throws Exception {
    int failed = 0;

    // Favorit
    JSONArray liked = songs(cookie, "VLLM");
    Set<String> remote = ids(liked);
    List<String> local = local("fav", "");
    Core.change("syncImport", "name", "", "items", liked);
    Collections.reverse(local); // yang terbaru disukai paling akhir
    for (String id : local) {
      if (remote.contains(video(id))) continue;
      try {
        post(cookie, "like/like", Core.obj("target", Core.obj("videoId", video(id))));
      } catch (IOException e) {
        failed++;
      }
    }

    // Playlist, dicocokkan lewat nama
    Map<String, String> playlists = playlists(cookie);
    List<String> names = new ArrayList<>();
    JSONArray lists = Core.state().optJSONArray("lists");
    for (int i = 0; lists != null && i < lists.length(); i++)
      names.add(lists.getJSONObject(i).getString("name"));

    for (Map.Entry<String, String> p : playlists.entrySet()) {
      String name = p.getKey();
      try {
        JSONArray rows = songs(cookie, "VL" + p.getValue());
        Set<String> there = ids(rows);
        List<String> here = names.contains(name) ? local("list", name) : new ArrayList<>();
        Core.change("syncImport", "name", name, "items", rows);
        for (String id : here) {
          if (there.contains(video(id))) continue;
          JSONObject action =
              Core.obj("action", "ACTION_ADD_VIDEO", "addedVideoId", video(id));
          post(
              cookie,
              "browse/edit_playlist",
              Core.obj("playlistId", p.getValue(), "actions", new JSONArray().put(action)));
        }
      } catch (IOException e) {
        failed++;
      }
    }

    for (String name : names) {
      if (playlists.containsKey(name)) continue;
      JSONArray videos = new JSONArray();
      for (String id : local("list", name)) videos.put(video(id));
      if (videos.length() == 0) continue;
      try {
        post(cookie, "playlist/create", Core.obj("title", name, "videoIds", videos));
      } catch (IOException e) {
        failed++;
      }
    }
    return failed;
  }

  /** Lagu YouTube di favorit atau playlist lokal. */
  private static List<String> local(String src, String name) {
    List<String> out = new ArrayList<>();
    for (int at = 0; at < 5000; ) {
      JSONObject batch = Core.run("browse", "src", src, "name", name, "offset", at, "limit", 150);
      JSONArray items = batch.optJSONArray("items");
      if (items == null || items.length() == 0) break;
      for (int i = 0; i < items.length(); i++) {
        String id = items.optJSONObject(i).optString("id");
        if (id.startsWith("ytm:") && !video(id).isEmpty()) out.add(id);
      }
      at += items.length();
      if (at >= batch.optInt("total")) break;
    }
    return out;
  }

  private static String video(String id) {
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("[?&]v=([\\w-]{11})").matcher(id);
    return m.find() ? m.group(1) : "";
  }

  private static Set<String> ids(JSONArray rows) {
    Set<String> out = new HashSet<>();
    for (int i = 0; i < rows.length(); i++) out.add(video(rows.optJSONObject(i).optString("id")));
    return out;
  }

  /** Nama playlist (maks. 50 huruf, batas Bluesic) ke ID playlist. */
  private static Map<String, String> playlists(String cookie) throws Exception {
    Map<String, String> out = new LinkedHashMap<>();
    for (JSONObject page : pages(cookie, "FEmusic_liked_playlists"))
      for (JSONObject item : find(page, "musicTwoRowItemRenderer")) {
        List<JSONObject> target = find(item, "browseEndpoint");
        if (target.isEmpty()) continue;
        String id = target.get(0).optString("browseId");
        if (!id.startsWith("VL") || id.equals("VLLM") || id.equals("VLSE")) continue;
        String name = text(item.optJSONObject("title")).trim();
        if (name.length() > 50) name = name.substring(0, 50).trim();
        if (!name.isEmpty()) out.put(name, id.substring(2));
      }
    return out;
  }

  private static JSONArray songs(String cookie, String browseId) throws Exception {
    JSONArray rows = new JSONArray();
    for (JSONObject page : pages(cookie, browseId))
      for (JSONObject item : find(page, "musicResponsiveListItemRenderer")) {
        JSONObject data = item.optJSONObject("playlistItemData");
        JSONArray columns = item.optJSONArray("flexColumns");
        if (data == null || columns == null) continue;
        String url = "https://www.youtube.com/watch?v=" + data.optString("videoId");
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
          List<JSONObject> t =
              i < columns.length() ? find(columns.get(i), "text") : new ArrayList<>();
          texts.add(t.isEmpty() ? "" : text(t.get(0)));
        }
        long ms = 0;
        for (JSONObject t : find(item.opt("fixedColumns"), "text")) {
          String time = text(t);
          if (!time.matches("(\\d+:)?\\d+:\\d\\d")) continue;
          for (String part : time.split(":")) ms = ms * 60 + Long.parseLong(part);
          ms *= 1000;
        }
        String cover = "";
        for (JSONObject t : find(item.opt("thumbnail"), "thumbnail")) {
          JSONArray all = t.optJSONArray("thumbnails");
          if (all != null && all.length() > 0)
            cover = all.getJSONObject(all.length() - 1).optString("url");
        }
        rows.put(
            Core.obj(
                "id", "ytm:" + url,
                "title", texts.get(0),
                "artist", texts.get(1).split(" • ")[0],
                "ms", ms,
                "cover", cover));
      }
    return rows;
  }

  /** Halaman pertama beserta lanjutannya (maks. 50 halaman). */
  private static List<JSONObject> pages(String cookie, String browseId) throws Exception {
    List<JSONObject> out = new ArrayList<>();
    JSONObject body = Core.obj("browseId", browseId);
    String query = "";
    for (int i = 0; i < 50; i++) {
      JSONObject page = post(cookie, "browse" + query, body);
      out.add(page);
      List<JSONObject> next = find(page, "continuationCommand");
      List<JSONObject> old = find(page, "nextContinuationData");
      if (!next.isEmpty()) {
        body = Core.obj("continuation", next.get(0).getString("token"));
        query = "";
      } else if (!old.isEmpty()) {
        String token = URLEncoder.encode(old.get(0).getString("continuation"), "UTF-8");
        body = new JSONObject();
        query = "?ctoken=" + token + "&continuation=" + token + "&type=next";
      } else break;
    }
    return out;
  }

  /** Semua objek dengan nama kunci tertentu, di kedalaman mana pun, berurutan. */
  private static List<JSONObject> find(Object node, String key) {
    List<JSONObject> out = new ArrayList<>();
    walk(node, key, out);
    return out;
  }

  private static void walk(Object node, String key, List<JSONObject> out) {
    if (node instanceof JSONObject) {
      JSONObject o = (JSONObject) node;
      for (Iterator<String> keys = o.keys(); keys.hasNext(); ) {
        String k = keys.next();
        Object child = o.opt(k);
        if (k.equals(key) && child instanceof JSONObject) out.add((JSONObject) child);
        else walk(child, key, out);
      }
    } else if (node instanceof JSONArray) {
      JSONArray a = (JSONArray) node;
      for (int i = 0; i < a.length(); i++) walk(a.opt(i), key, out);
    }
  }

  private static String text(JSONObject t) {
    StringBuilder s = new StringBuilder();
    JSONArray runs = t == null ? null : t.optJSONArray("runs");
    for (int i = 0; runs != null && i < runs.length(); i++)
      s.append(runs.optJSONObject(i).optString("text"));
    return s.toString();
  }

  private static JSONObject post(String cookie, String path, JSONObject body) throws Exception {
    String sapisid = null;
    for (String part : cookie.split(";\\s*"))
      if (part.startsWith("SAPISID=")) sapisid = part.substring(8);
    if (sapisid == null) throw new IOException("Sesi habis, keluar lalu masuk lagi");
    long now = System.currentTimeMillis() / 1000;
    StringBuilder hash = new StringBuilder();
    for (byte b :
        MessageDigest.getInstance("SHA-1")
            .digest((now + " " + sapisid + " " + ORIGIN).getBytes(StandardCharsets.UTF_8)))
      hash.append(String.format("%02x", b & 255));
    SimpleDateFormat day = new SimpleDateFormat("yyyyMMdd", Locale.US);
    day.setTimeZone(TimeZone.getTimeZone("UTC"));
    body.put(
        "context",
        Core.obj(
            "client",
            Core.obj(
                "clientName", "WEB_REMIX",
                "clientVersion", "1." + day.format(new Date()) + ".01.00",
                "hl", "id")));
    HttpURLConnection c =
        (HttpURLConnection)
            new URL(
                    ORIGIN
                        + "/youtubei/v1/"
                        + path
                        + (path.contains("?") ? "&" : "?")
                        + "prettyPrint=false")
                .openConnection();
    try {
      c.setRequestMethod("POST");
      c.setDoOutput(true);
      c.setConnectTimeout(20000);
      c.setReadTimeout(30000);
      c.setRequestProperty("Content-Type", "application/json");
      c.setRequestProperty("Cookie", cookie);
      c.setRequestProperty("Origin", ORIGIN);
      c.setRequestProperty("X-Goog-AuthUser", "0");
      c.setRequestProperty("Authorization", "SAPISIDHASH " + now + "_" + hash);
      try (OutputStream out = c.getOutputStream()) {
        out.write(body.toString().getBytes(StandardCharsets.UTF_8));
      }
      int code = c.getResponseCode();
      if (code != 200) throw new IOException("YouTube HTTP " + code);
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      try (InputStream in = c.getInputStream()) {
        byte[] buffer = new byte[8192];
        for (int n; (n = in.read(buffer)) > 0; ) bytes.write(buffer, 0, n);
      }
      return new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
    } finally {
      c.disconnect();
    }
  }
}
