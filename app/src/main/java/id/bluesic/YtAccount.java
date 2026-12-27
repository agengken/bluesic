package id.bluesic;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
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
  static final int LOGIN = 701;
  private static final String ORIGIN = "https://music.youtube.com";
  private static final java.util.concurrent.ExecutorService IO =
      java.util.concurrent.Executors.newSingleThreadExecutor();
  private static final android.os.Handler MAIN =
      new android.os.Handler(android.os.Looper.getMainLooper());
  private static final long INTERVAL = 300_000L;
  private static Context app;
  private static Runnable observer;
  private static volatile int session;
  private static int workerSession;
  private static boolean running, again;
  private static long last;
  private static final Runnable FLUSH = () -> start();
  private static final Runnable POLL = new Runnable() {
    @Override public void run() {
      if (observer == null) return;
      start();
      MAIN.postDelayed(this, INTERVAL);
    }
  };

  static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences("ytm", 0);
  }

  static void restore(Context context) {
    app = context.getApplicationContext();
    SharedPreferences p = prefs(app);
    Core.run("collection", "id", p.contains("cookie") ? p.getString("profile", "") : "");
  }

  static void resume(Runnable callback) {
    observer = callback;
    MAIN.removeCallbacks(POLL);
    MAIN.postDelayed(POLL, INTERVAL);
    if (last == 0 || android.os.SystemClock.elapsedRealtime() - last >= 30_000L) start();
  }

  static void pause(Runnable callback) {
    if (observer != callback) return;
    observer = null;
    MAIN.removeCallbacks(POLL);
  }

  static void changed() {
    MAIN.post(() -> {
      if (app == null || !prefs(app).contains("cookie")) return;
      MAIN.removeCallbacks(FLUSH);
      MAIN.postDelayed(FLUSH, 1800);
    });
  }

  private static void reset() {
    synchronized (Core.class) {
      session++;
      last = 0;
      running = again = false;
      MAIN.removeCallbacks(FLUSH);
      prefs(app).edit().clear().apply();
      Core.change("collection", "id", "");
    }
  }

  static void login(Context context, String cookie) {
    Core.init(context);
    reset();
    prefs(app).edit().putString("cookie", cookie).apply();
    start();
  }

  static String status(Context c) {
    SharedPreferences p = prefs(c);
    if (!p.contains("cookie")) return "Masuk · Favorit dan playlist otomatis dua arah";
    if (running) return "Menyinkronkan koleksi…";
    return p.getString("status", "Sinkron otomatis aktif");
  }

  static void menu(Activity a, Runnable refresh) {
    if (!prefs(a).contains("cookie")) {
      a.startActivityForResult(new Intent(a, LoginActivity.class), LOGIN);
      return;
    }
    new AlertDialog.Builder(a)
        .setTitle("Akun YouTube Music")
        .setMessage(status(a) + "\n\nFavorit dan lagu YouTube di playlist ditambahkan otomatis "
            + "ke HP dan akun. Penghapusan tetap lokal. Keluar untuk kembali "
            + "ke koleksi HP sebelum login.")
        .setPositiveButton("Tutup", null)
        .setNegativeButton("Keluar", (d, which) -> {
          reset();
          android.webkit.CookieManager.getInstance().removeAllCookies(null);
          refresh.run();
        }).show();
  }

  private static void checkSession() throws InterruptedException {
    if (session != workerSession) throw new InterruptedException();
  }

  private static void notifyUi() {
    if (observer != null) observer.run();
  }

  private static void start() {
    String cookie = prefs(app).getString("cookie", null);
    if (cookie == null) return;
    if (running) { again = true; return; }
    int current = session;
    running = true;
    last = android.os.SystemClock.elapsedRealtime();
    MAIN.post(() -> { if (session == current && running) notifyUi(); });
    IO.execute(() -> {
      workerSession = current;
      String status;
      try {
        String profile = identify(cookie);
        synchronized (Core.class) {
          checkSession();
          String old = prefs(app).getString("profile", "");
          if (!old.isEmpty() && !old.equals(profile)) throw new IOException("Akun berubah");
          if (old.isEmpty()) {
            if (!profile.equals(Core.change("collection", "id", profile).optString("account")))
              throw new IOException("Koleksi belum siap");
            prefs(app).edit().putString("profile", profile).apply();
            MAIN.post(() -> { if (session == current) notifyUi(); });
          }
        }
        int failed = sync(cookie);
        status = failed == 0 ? "Otomatis dua arah · Terakhir "
            + new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date())
            : "Sebagian belum sinkron · Akan dicoba lagi";
      } catch (Exception e) {
        status = "Belum sinkron · Periksa koneksi atau masuk ulang";
      }
      String message = status;
      MAIN.post(() -> {
        if (current != session) return;
        prefs(app).edit().putString("status", message).apply();
        running = false;
        notifyUi();
        if (again) {
          again = false;
          changed();
        }
      });
    });
  }

  private static String identify(String cookie) throws Exception {
    JSONObject response = post(cookie, "account/account_menu", new JSONObject());
    List<JSONObject> headers = find(response, "activeAccountHeaderRenderer");
    if (headers.size() != 1) throw new IOException("Akun tidak dikenali");
    JSONObject header = headers.get(0);
    String channel = header.optString("channelId", "").trim();
    String handle = text(header.optJSONObject("channelHandle")).trim();
    String email = text(header.optJSONObject("email")).trim();
    String key;
    if (channel.matches("UC[a-zA-Z0-9_-]{22}")) key = "channel:" + channel;
    else if (email.contains("@") && !email.contains("*"))
      key = "email:" + email.toLowerCase(Locale.ROOT) + "/" + handle;
    else if (handle.startsWith("@") && handle.length() > 1) key = "handle:" + handle;
    else throw new IOException("Identitas belum tersedia");
    String display=text(header.optJSONObject("accountName")).trim();
    String photo="";
    JSONObject pictures=header.optJSONObject("accountPhoto");
    JSONArray thumbnails=pictures==null?null:pictures.optJSONArray("thumbnails");
    if(thumbnails!=null && thumbnails.length()>0)
      photo=thumbnails.getJSONObject(thumbnails.length()-1).optString("url");
    byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
    String profile=Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    synchronized(Core.class) {
      checkSession();
      if(profile.equals(prefs(app).getString("profile",profile)))
        prefs(app).edit().putString("display",display.isEmpty()?"Pendengar Bluesic":display)
            .putString("photo",photo).apply();
    }
    return profile;
  }

  private static int sync(String cookie) throws Exception {
    int failed = 0;

    // Favorit
    JSONArray liked = songs(cookie, "VLLM");
    Set<String> remote = ids(liked);
    List<String> local;
    synchronized (Core.class) {
      checkSession();
      local = local("fav", "");
      Core.change("syncImport", "name", "", "items", liked);
    }
    Collections.reverse(local); // yang terbaru disukai paling akhir
    for (String id : local) {
      if (!remote.add(video(id))) continue;
      try {
        post(cookie, "like/like", Core.obj("target", Core.obj("videoId", video(id))));
      } catch (IOException e) {
        failed++;
      }
    }

    Map<String, String> playlists = playlists(cookie);
    List<String> names = new ArrayList<>();
    JSONArray lists = Core.state().optJSONArray("lists");
    for (int i = 0; lists != null && i < lists.length(); i++) {
      JSONObject list = lists.getJSONObject(i);
      String name = list.getString("name");
      // Never export a linked list absent from this account or an ambiguous legacy title.
      if (list.isNull("playlistId")
          && playlists.values().stream().noneMatch(name::equalsIgnoreCase)) names.add(name);
    }

    for (Map.Entry<String, String> p : playlists.entrySet()) {
      String remoteId = p.getKey();
      try {
        JSONArray rows = songs(cookie, "VL" + remoteId);
        Set<String> there = ids(rows);
        checkSession();
        List<String> here;
        synchronized (Core.class) {
          checkSession();
          String name = Core.change("bindPlaylist", "name", p.getValue(), "id", remoteId)
              .getString("name");
          Core.change("syncImport", "name", name, "items", rows);
          here = local("list", name);
        }
        for (String id : here) {
          if (!there.add(video(id))) continue;
          JSONObject action =
              Core.obj("action", "ACTION_ADD_VIDEO", "addedVideoId", video(id));
          post(
              cookie,
              "browse/edit_playlist",
              Core.obj("playlistId", remoteId, "actions", new JSONArray().put(action)));
        }
      } catch (IOException e) {
        failed++;
      }
    }

    for (String name : names) {

      JSONArray videos = new JSONArray();
      for (String id : local("list", name)) videos.put(video(id));
      if (videos.length() == 0) continue;
      try {
        JSONObject created = post(cookie, "playlist/create",
            Core.obj("title", name, "privacyStatus", "PRIVATE", "videoIds", videos));
        synchronized (Core.class) {
          checkSession();
          String id = created.optString("playlistId");
          if (id.isEmpty() || Core.change("bindPlaylist", "id", id, "name", name,
              "created", true).has("error")) failed++;
        }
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
      JSONObject batch = Core.run("browse", "src", src, "name", name, "offset", at, "limit", 150, "idsOnly", true);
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

  /** ID playlist ke judul. Dua playlist boleh memiliki judul sama. */
  private static Map<String, String> playlists(String cookie) throws Exception {
    Map<String, String> out = new LinkedHashMap<>();
    for (JSONObject page : pages(cookie, "FEmusic_liked_playlists"))
      for (JSONObject item : find(page, "musicTwoRowItemRenderer")) {
        List<JSONObject> target = find(item, "browseEndpoint");
        if (target.isEmpty()) continue;
        String id = target.get(0).optString("browseId");
        if (!id.startsWith("VL") || id.equals("VLLM") || id.equals("VLSE")) continue;
        String name = text(item.optJSONObject("title")).trim();

        if (!name.isEmpty()) out.put(id.substring(2), name);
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
        String videoId = data.optString("videoId");
        if (!videoId.matches("[a-zA-Z0-9_-]{11}")) continue;
        String url = "https://www.youtube.com/watch?v=" + videoId;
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
    return runs == null && t != null ? t.optString("simpleText", "") : s.toString();
  }

  private static JSONObject post(String cookie, String path, JSONObject body) throws Exception {
    checkSession();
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
      c.setInstanceFollowRedirects(false);
      c.setRequestMethod("POST");
      c.setDoOutput(true);
      c.setConnectTimeout(20000);
      c.setReadTimeout(30000);
      c.setRequestProperty("Content-Type", "application/json");
      c.setRequestProperty("Cookie", cookie);
      c.setRequestProperty("Origin", ORIGIN);
      c.setRequestProperty("X-Goog-AuthUser", "0");
      c.setRequestProperty("Authorization", "SAPISIDHASH " + now + "_" + hash);
      checkSession();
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
      JSONObject result = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
      if (result.has("error") || "STATUS_FAILED".equals(result.optString("status")))
        throw new IOException("Permintaan ditolak");
      return result;
    } finally {
      c.disconnect();
    }
  }
}
