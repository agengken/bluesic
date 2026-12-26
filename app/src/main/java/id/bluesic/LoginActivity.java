package id.bluesic;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.*;

/** Login Google di halaman resmi; yang disimpan hanya cookie sesi YouTube Music. */
public final class LoginActivity extends Activity {
  private WebView web;

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    web = new WebView(this);
    web.getSettings().setJavaScriptEnabled(true);
    web.getSettings().setDomStorageEnabled(true);
    web.getSettings()
        .setUserAgentString(web.getSettings().getUserAgentString().replace("; wv", ""));
    web.setWebViewClient(
        new WebViewClient() {
          @Override
          public void onPageFinished(WebView view, String url) {
            android.net.Uri page = android.net.Uri.parse(url);
            if (!"https".equals(page.getScheme()) || !"music.youtube.com".equals(page.getAuthority())
                || isFinishing()) return;
            String cookie = CookieManager.getInstance().getCookie("https://music.youtube.com");
            if (cookie == null || !java.util.regex.Pattern.compile("(?:^|;\\s*)SAPISID=[^;]+").matcher(cookie).find()) return;
            YtAccount.prefs(LoginActivity.this).edit().putString("cookie", cookie).putBoolean("autoImport", false).apply();
            android.widget.Toast.makeText(
                    LoginActivity.this,
                    "Berhasil masuk. Pilih cara sinkron di Pengaturan → Akun YouTube Music.",
                    android.widget.Toast.LENGTH_LONG)
                .show();
            setResult(RESULT_OK);
            finish();
          }
        });
    setContentView(web);
    web.loadUrl(
        "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com");
  }

  @Override
  protected void onDestroy() {
    web.destroy();
    super.onDestroy();
  }
}
