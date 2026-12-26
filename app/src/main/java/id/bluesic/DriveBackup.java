package id.bluesic;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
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

/** Cadangan data ke folder tersembunyi aplikasi di Google Drive milik pengguna. */
final class DriveBackup {
  static final int REQUEST = 9101;
  private static final int BACKUP = 1, RESTORE = 2;
  private static final String FILES = "https://www.googleapis.com/drive/v3/files";
  private static final java.util.concurrent.ExecutorService IO =
      java.util.concurrent.Executors.newSingleThreadExecutor();
  private static int pending;

  static void menu(Activity a) {
    new AlertDialog.Builder(a)
        .setTitle("Cadangan Google")
        .setItems(
            new String[] {"Cadangkan sekarang", "Pulihkan dari Google"},
            (d, which) -> {
              if (which == 0) start(a, BACKUP);
              else
                new AlertDialog.Builder(a)
                    .setMessage("Data di HP ini diganti dengan cadangan. Lanjut?")
                    .setPositiveButton("Pulihkan", (x, y) -> start(a, RESTORE))
                    .setNegativeButton("Batal", null)
                    .show();
            })
        .show();
  }

  private static AuthorizationRequest request() {
    return AuthorizationRequest.builder()
        .setRequestedScopes(
            Collections.singletonList(
                new Scope("https://www.googleapis.com/auth/drive.appdata")))
        .build();
  }

  private static void start(Activity a, int action) {
    pending = action;
    Identity.getAuthorizationClient(a)
        .authorize(request())
        .addOnSuccessListener(
            a,
            r -> {
              if (!r.hasResolution()) {
                run(a, r, action);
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

  /** Dipanggil dari onActivityResult setelah pengguna memilih akun. */
  static void result(Activity a, Intent data) {
    try {
      run(a, Identity.getAuthorizationClient(a).getAuthorizationResultFromIntent(data), pending);
    } catch (ApiException e) {
      say(a, "Login Google dibatalkan atau gagal (" + e.getStatusCode() + ")");
    }
  }

  /** Cadangan otomatis, hanya setelah pengguna pernah mencadangkan atau memulihkan. */
  static void auto(Context context) {
    Context c = context.getApplicationContext();
    SharedPreferences cloud = c.getSharedPreferences("cloud", 0);
    if (!cloud.getBoolean("auto", false)) return;
    String data = snapshot(c);
    if (data.hashCode() == cloud.getInt("hash", 0)) return;
    Identity.getAuthorizationClient(c)
        .authorize(request())
        .addOnSuccessListener(
            r -> {
              if (r.hasResolution() || r.getAccessToken() == null) return;
              IO.execute(
                  () -> {
                    try {
                      upload(r.getAccessToken(), data);
                      done(c, data);
                    } catch (Exception ignored) {
                      // Dicoba lagi saat aplikasi ditutup berikutnya.
                    }
                  });
            });
  }

  private static void run(Activity a, AuthorizationResult r, int action) {
    String token = r.getAccessToken();
    if (token == null) {
      say(a, "Google tidak memberi izin");
      return;
    }
    Context c = a.getApplicationContext();
    String data = action == BACKUP ? snapshot(c) : null;
    say(a, action == BACKUP ? "Mencadangkan..." : "Memulihkan...");
    IO.execute(
        () -> {
          try {
            if (action == BACKUP) {
              upload(token, data);
              done(c, data);
              a.runOnUiThread(() -> say(a, "Cadangan tersimpan"));
              return;
            }
            JSONArray files = list(token);
            if (files.length() == 0) {
              a.runOnUiThread(() -> say(a, "Belum ada cadangan di akun ini"));
              return;
            }
            String id = files.getJSONObject(0).getString("id");
            JSONObject backup =
                new JSONObject(http("GET", FILES + "/" + id + "?alt=media", token, null, null));
            a.runOnUiThread(() -> apply(a, backup));
          } catch (Exception e) {
            a.runOnUiThread(() -> say(a, "Gagal: " + e.getMessage()));
          }
        });
  }

  private static String snapshot(Context c) {
    return new JSONObject(c.getSharedPreferences("player", 0).getAll()).toString();
  }

  private static void done(Context c, String data) {
    c.getSharedPreferences("cloud", 0)
        .edit()
        .putBoolean("auto", true)
        .putInt("hash", data.hashCode())
        .apply();
  }

  /** Tulis data lalu mulai ulang agar mesin Rust membaca data baru. */
  private static void apply(Activity a, JSONObject backup) {
    if (!backup.has("state")) {
      say(a, "Cadangan tidak terbaca");
      return;
    }
    SharedPreferences.Editor edit = a.getSharedPreferences("player", 0).edit().clear();
    for (Iterator<String> keys = backup.keys(); keys.hasNext(); ) {
      String key = keys.next();
      edit.putString(key, backup.optString(key));
    }
    edit.commit();
    done(a, snapshot(a));
    Intent launch = a.getPackageManager().getLaunchIntentForPackage(a.getPackageName());
    a.startActivity(Intent.makeRestartActivityTask(launch.getComponent()));
    Runtime.getRuntime().exit(0);
  }

  /** Cadangan yang ada, terbaru lebih dulu. */
  private static JSONArray list(String token) throws Exception {
    String url =
        FILES + "?spaces=appDataFolder&orderBy=modifiedTime%20desc&fields=files(id)";
    return new JSONObject(http("GET", url, token, null, null)).getJSONArray("files");
  }

  /** Buat file baru dulu, baru buang yang lama. Tiga versi terakhir disimpan. */
  private static void upload(String token, String data) throws Exception {
    String edge = "bluesic-" + System.currentTimeMillis();
    String body =
        "--" + edge + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n"
            + "{\"name\":\"bluesic.json\",\"parents\":[\"appDataFolder\"]}"
            + "\r\n--" + edge + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n"
            + data
            + "\r\n--" + edge + "--";
    http(
        "POST",
        "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart",
        token,
        "multipart/related; boundary=" + edge,
        body);
    JSONArray files = list(token);
    for (int i = 3; i < files.length(); i++)
      http("DELETE", FILES + "/" + files.getJSONObject(i).getString("id"), token, null, null);
  }

  private static String http(String method, String url, String token, String type, String body)
      throws IOException {
    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
    try {
      c.setRequestMethod(method);
      c.setConnectTimeout(20000);
      c.setReadTimeout(30000);
      c.setRequestProperty("Authorization", "Bearer " + token);
      if (body != null) {
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", type);
        try (OutputStream out = c.getOutputStream()) {
          out.write(body.getBytes(StandardCharsets.UTF_8));
        }
      }
      int code = c.getResponseCode();
      if (code / 100 != 2) throw new IOException("Drive HTTP " + code);
      if (code == 204) return "";
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      try (InputStream in = c.getInputStream()) {
        byte[] buffer = new byte[8192];
        for (int n; (n = in.read(buffer)) > 0; ) bytes.write(buffer, 0, n);
      }
      return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    } finally {
      c.disconnect();
    }
  }

  private static void say(Activity a, String text) {
    android.widget.Toast.makeText(a, text, android.widget.Toast.LENGTH_LONG).show();
  }
}
