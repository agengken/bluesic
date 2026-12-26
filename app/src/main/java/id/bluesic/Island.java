package id.bluesic;

import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

/** Pil lirik mengambang di atas aplikasi lain (butuh izin "tampil di atas"). */
final class Island {
  private static final Handler main = new Handler(Looper.getMainLooper());
  private static TextView view;
  private static PlayerService owner;

  private static final Runnable tick =
      new Runnable() {
        @Override
        public void run() {
          if (view == null) return;
          boolean playing = owner.playing && owner.song != null;
          view.setVisibility(playing ? View.VISIBLE : View.GONE);
          if (playing) {
            String line = owner.currentLine().optString("text");
            String next = "♪  " + (line.isEmpty() ? owner.song.optString("title") : line);
            if (!next.contentEquals(view.getText())) view.setText(next);
          }
          main.postDelayed(this, 350);
        }
      };

  static boolean shown() {
    return view != null;
  }

  static void show(PlayerService service) {
    if (view != null) return;
    float d = service.getResources().getDisplayMetrics().density;
    TextView pill = new TextView(service);
    pill.setTextColor(0xffffffff);
    pill.setTextSize(13);
    pill.setMaxLines(1);
    pill.setEllipsize(TextUtils.TruncateAt.END);
    pill.setMaxWidth((int) (260 * d));
    pill.setPadding((int) (16 * d), (int) (7 * d), (int) (16 * d), (int) (7 * d));
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(0xee000000);
    bg.setCornerRadius(40 * d);
    pill.setBackground(bg);
    pill.setOnClickListener(
        v ->
            service.startActivity(
                new Intent(service, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
    WindowManager.LayoutParams p =
        new WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT);
    p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
    p.y = (int) (6 * d);
    try {
      service.getSystemService(WindowManager.class).addView(pill, p);
    } catch (RuntimeException e) {
      return;
    }
    owner = service;
    view = pill;
    main.post(tick);
  }

  static void hide() {
    if (view == null) return;
    main.removeCallbacks(tick);
    owner.getSystemService(WindowManager.class).removeView(view);
    view = null;
    owner = null;
  }
}
