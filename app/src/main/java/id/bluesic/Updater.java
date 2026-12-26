package id.bluesic;

import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Environment;
import android.widget.LinearLayout;
import android.widget.Toast;
import org.json.JSONObject;

/** Cek rilis terbaru di GitHub, unduh, lalu buka pemasang Android. */
final class Updater {
  private static final String LATEST =
      "https://api.github.com/repos/agengken/bluesic/releases/latest";

  static void check(MainActivity a) {
    MediaFiles.NETWORK.execute(
        () -> {
          try {
            JSONObject release = new JSONObject(MediaFiles.text(LATEST, 500000));
            // Tag "build-N"; versionCode aplikasi = N + 100.
            int code = Integer.parseInt(release.getString("tag_name").replace("build-", "")) + 100;
            long mine =
                a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionCode;
            if (code <= mine) return;
            String url =
                release.getJSONArray("assets").getJSONObject(0).getString("browser_download_url");
            a.runOnUiThread(
                () -> {
                  if (a.isDestroyed()) return;
                  LinearLayout l = a.sheet("Update tersedia");
                  a.option(
                      l,
                      R.drawable.v_download,
                      "Unduh dan pasang",
                      release.optString("name"),
                      () -> download(a, url, code));
                });
          } catch (Exception ignored) {
          }
        });
  }

  private static void download(MainActivity a, String url, int code) {
    Context app = a.getApplicationContext();
    if (!app.getPackageManager().canRequestPackageInstalls()) {
      Toast.makeText(app, "Izinkan Bluesic memasang aplikasi, lalu buka ulang.", 1).show();
      a.startActivity(
          new Intent(
              android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
              Uri.parse("package:" + app.getPackageName())));
      return;
    }
    DownloadManager manager = app.getSystemService(DownloadManager.class);
    long id =
        manager.enqueue(
            new DownloadManager.Request(Uri.parse(url))
                .setTitle("Update Bluesic")
                .setMimeType("application/vnd.android.package-archive")
                .setDestinationInExternalFilesDir(
                    app,
                    Environment.DIRECTORY_DOWNLOADS,
                    "bluesic-" + code + "-" + System.currentTimeMillis() + ".apk"));
    Toast.makeText(app, "Mengunduh update…", 1).show();
    new Thread(
            () -> {
              // Tunggu sampai selesai; DownloadManager memberi null selama belum berhasil.
              for (int i = 0; i < 600; i++) {
                Uri file = manager.getUriForDownloadedFile(id);
                if (file != null) {
                  a.runOnUiThread(
                      () ->
                          a.startActivity(
                              new Intent(Intent.ACTION_VIEW)
                                  .setDataAndType(file, "application/vnd.android.package-archive")
                                  .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)));
                  return;
                }
                android.os.SystemClock.sleep(1000);
              }
            })
        .start();
  }
}
