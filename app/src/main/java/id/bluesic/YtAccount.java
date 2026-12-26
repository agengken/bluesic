package id.bluesic;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.Toast;
import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.Scope;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/**
 * Sinkron lagu disukai dan playlist lewat YouTube Data API v3, masuk dengan akun Google yang sudah
 * ada di HP. Hanya menambah, tidak pernah menghapus.
 */
final class YtAccount {
  static final int REQUEST = 9102;
  private static final String API = "https://www.googleapis.com/youtube/v3/";
  private static final java.util.concurrent.ExecutorService IO =
      java.util.concurrent.Executors.newSingleThreadExecutor();
  private static long last;
  private static Runnable pending;

  static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences("ytm", 0);
  }

  private static AuthorizationRequest request() {
    return AuthorizationRequest.builder()
        .setRequestedScopes(
            Collections.singletonList(new Scope("https://www.googleapis.com/auth/youtube")))
        .build();
  }

  /** Sekali saja saat aplikasi pertama dibuka. */
  static void first(Activity a, Runnable refresh) {
    if (prefs(a).getBoolean("asked", false)) return;
    prefs(a).edit().putBoolean("asked", true).apply();
    connect(a, refresh);
  }

  static void menu(Activity a, Runnable refresh) {
    if (!prefs(a).getBoolean("on", false)) {
      connect(a, refresh);
      return;
    }
    new AlertDialog.Builder(a)
        .setTitle("Akun YouTube")
        .setItems(
            new String[] {"Sinkron sekarang", "Matikan sinkron"},
            (d, which) -> {
              if (which == 0) connect(a, refresh);
              else prefs(a).edit().putBoolean("on", false).apply();
            })
        .show();
  }

  private static void connect(Activity a, Runnable refresh) {
    pending = refresh;
    Identity.getAuthorizationClient(a)
        .authorize(request())
        .addOnSuccessListener(
            a,
            r -> {
              if (!r.hasResolution()) {
                accept(a, r, refresh);
                return;
              }
              try {
                a.startIntentSenderForResult(
                    r.getPendingIntent().getIntentSender(), REQUEST, null, 0, 0, 0);
              } catch (Exception e) {
                say(a, "Login Google gagal: " + e.getMessage());
              }
            })
        .addOnFailureListener(a, e -> say(a, "Login Google gagal: " + e.getMessage()));
  }

  static void result(Activity a, Intent data) {
    try {
      accept(
          a,
          Identity.getAuthorizationClient(a).getAuthorizationResultFromIntent(data),
          pending != null ? pending : () -> {});
    } catch (ApiException e) {
      say(a, "Login Google dibatalkan atau gagal (" + e.getStatusCode() + ")");
    }
  }

  private static void accept(Activity a, AuthorizationResult r, Runnable refresh) {
    if (r.getAccessToken() == null) {
      say(a, "Google tidak memberi izin");
      return;
    }
    prefs(a).edit().putBoolean("on", true).apply();
    say(a, "Sinkron berjalan...");
    start(a, r.getAccessToken(), refresh, true);
  }

  /** Otomatis saat aplikasi dibuka atau ditutup; tanpa jendela apa pun. */
  static void auto(Activity a, Runnable refresh) {
    if (!prefs(a).getBoolean("on", false)) return;
    if (System.currentTimeMillis() - last < 120000) return;
    Identity.getAuthorizationClient(a.getApplicationContext())
        .authorize(request())
        .addOnSuccessListener(
            r -> {
              if (!r.hasResolution() && r.getAccessToken() != null)
                start(a, r.getAccessToken(), refresh, false);
            });
  }

  private static void start(Activity a, String token, Runnable refresh, boolean loud) {
    last = System.currentTimeMillis();
    IO.execute(
        () -> {
          String message;
          try {
            sync(token);
            message = "Sinkron selesai";
          } catch (Exception e) {
            message = "Sinkron gagal: " + e.getMessage();
          }
          String text = message;
          a.runOnUiThread(
              () -> {
                if (a.isDestroyed()) return;
                if (loud) say(a, text);
                refresh.run();
              });
        });
  }

  private static void say(Activity a, String text) {
    Toast.makeText(a, text, Toast.LENGTH_LONG).show();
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

  private static void sync(String token) throws Exception {
    // Lagu disukai (hanya kategori Musik yang diambil)
    JSONArray liked = new JSONArray();
    Set<String> remote = new HashSet<>();
    for (JSONObject v : all(token, "videos?part=snippet&myRating=like")) {
      JSONObject info = v.getJSONObject("snippet");
      String id = v.getString("id");
      remote.add(id);
      if (info.optString("categoryId").equals("10"))
        liked.put(song(id, info, info.optString("channelTitle")));
    }
    List<String> local = local("fav", "");
    Core.change("syncImport", "name", "", "items", liked);
    Collections.reverse(local);
    for (String id : local)
      if (!remote.contains(video(id)))
        http(token, "videos/rate?rating=like&id=" + video(id), null, true);

    // Playlist, dicocokkan lewat nama
    Map<String, String> playlists = new LinkedHashMap<>();
    for (JSONObject p : all(token, "playlists?part=snippet&mine=true")) {
      String name = p.getJSONObject("snippet").optString("title").trim();
      if (name.length() > 50) name = name.substring(0, 50).trim();
      if (!name.isEmpty()) playlists.put(name, p.getString("id"));
    }
    List<String> names = new ArrayList<>();
    JSONArray lists = Core.state().optJSONArray("lists");
    for (int i = 0; lists != null && i < lists.length(); i++)
      names.add(lists.getJSONObject(i).getString("name"));

    for (Map.Entry<String, String> p : playlists.entrySet()) {
      JSONArray rows = new JSONArray();
      Set<String> there = new HashSet<>();
      for (JSONObject item : all(token, "playlistItems?part=snippet&playlistId=" + p.getValue())) {
        JSONObject info = item.getJSONObject("snippet");
        String id = info.getJSONObject("resourceId").optString("videoId");
        there.add(id);
        String artist = info.optString("videoOwnerChannelTitle"); // kosong = video hilang
        if (!artist.isEmpty()) rows.put(song(id, info, artist));
      }
      List<String> here = names.contains(p.getKey()) ? local("list", p.getKey()) : new ArrayList<>();
      Core.change("syncImport", "name", p.getKey(), "items", rows);
      for (String id : here) if (!there.contains(video(id))) add(token, p.getValue(), id);
    }

    for (String name : names) {
      if (playlists.containsKey(name)) continue;
      List<String> songs = local("list", name);
      if (songs.isEmpty()) continue;
      JSONObject made =
          http(
              token,
              "playlists?part=snippet,status",
              Core.obj(
                  "snippet", Core.obj("title", name),
                  "status", Core.obj("privacyStatus", "private")),
              true);
      for (String id : songs) add(token, made.getString("id"), id);
    }
  }

  private static void add(String token, String playlist, String id) throws Exception {
    JSONObject resource = Core.obj("kind", "youtube#video", "videoId", video(id));
    http(
        token,
        "playlistItems?part=snippet",
        Core.obj("snippet", Core.obj("playlistId", playlist, "resourceId", resource)),
        true);
  }

  private static String url(String video) {
    return "ytm:https://www.youtube.com/watch?v=" + video;
  }

  private static JSONObject song(String video, JSONObject info, String artist) {
    JSONObject pics = info.optJSONObject("thumbnails");
    JSONObject pic = pics == null ? null : pics.optJSONObject("high");
    return Core.obj(
        "id", url(video),
        "title", info.optString("title"),
        "artist", artist.replace(" - Topic", ""),
        "cover", pic == null ? "" : pic.optString("url"));
  }

  /** Semua halaman hasil (maks. 100 halaman isi 50). */
  private static List<JSONObject> all(String token, String path) throws Exception {
    List<JSONObject> out = new ArrayList<>();
    String page = "";
    for (int i = 0; i < 100; i++) {
      JSONObject got = http(token, path + "&maxResults=50" + page, null, false);
      JSONArray items = got.optJSONArray("items");
      for (int n = 0; items != null && n < items.length(); n++) out.add(items.getJSONObject(n));
      String next = got.optString("nextPageToken");
      if (next.isEmpty()) break;
      page = "&pageToken=" + next;
    }
    return out;
  }

  private static JSONObject http(String token, String path, JSONObject body, boolean post)
      throws Exception {
    HttpURLConnection c = (HttpURLConnection) new URL(API + path).openConnection();
    try {
      c.setConnectTimeout(20000);
      c.setReadTimeout(30000);
      c.setRequestProperty("Authorization", "Bearer " + token);
      if (post) {
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        try (OutputStream out = c.getOutputStream()) {
          if (body != null) out.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
      }
      int code = c.getResponseCode();
      if (code / 100 != 2)
        throw new IOException("YouTube HTTP " + code + (code == 403 ? " (kuota atau izin)" : ""));
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      if (code != 204)
        try (InputStream in = c.getInputStream()) {
          byte[] buffer = new byte[8192];
          for (int n; (n = in.read(buffer)) > 0; ) bytes.write(buffer, 0, n);
        }
      String text = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
      return text.isEmpty() ? new JSONObject() : new JSONObject(text);
    } finally {
      c.disconnect();
    }
  }
}
