package id.bluesic;

import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONObject;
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
          int delay = 250;
          if (playing) {
            JSONObject cue = owner.currentLine();
            delay = owner.lyricDelay(cue);
            String line = cue.optString("text");
            int end = Math.min(line.length(), Math.max(0, cue.optInt("visible")));
            String next = "♪  " + (line.isEmpty() ? owner.song.optString("title") : line.substring(0, end));
            if (!next.contentEquals(view.getText())) view.setText(next);
          }
          main.postDelayed(this, delay);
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
    pill.setGravity(Gravity.CENTER);
    pill.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
    pill.setMaxWidth(Math.min((int) (380 * d),
        service.getResources().getDisplayMetrics().widthPixels - (int) (28 * d)));
    pill.setPadding((int) (16 * d), (int) (7 * d), (int) (16 * d), (int) (7 * d));
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(0xee000000);
    bg.setCornerRadius(19 * d);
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
