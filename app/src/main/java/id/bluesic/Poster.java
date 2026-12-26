package id.bluesic;

import android.graphics.*;
import android.text.TextPaint;
import android.text.TextUtils;
import org.json.JSONObject;

final class Poster {
  static void line(Canvas c, String text, Typeface face, float size, float y, int color) {
    TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    p.setTextSize(size);
    p.setTypeface(face);
    p.setTextAlign(Paint.Align.CENTER);
    p.setColor(color);
    c.drawText(TextUtils.ellipsize(text, p, 900, TextUtils.TruncateAt.END).toString(), 540, y, p);
  }

  static Bitmap render(
      JSONObject song, Bitmap art, Typeface bold, Typeface regular, int accent, boolean circle) {
    Bitmap out = Bitmap.createBitmap(1080, 1350, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(out);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    int r = 0, g = 0, b = 0;
    for (int x = 1; x < 8; x++)
      for (int y = 1; y < 8; y++) {
        int pixel = art.getPixel(art.getWidth() * x / 8, art.getHeight() * y / 8);
        r += Color.red(pixel);
        g += Color.green(pixel);
        b += Color.blue(pixel);
      }
    int tint = Color.rgb(16 + r / 74, 20 + g / 74, 34 + b / 74);
    p.setShader(new LinearGradient(0, 0, 580, 1350, tint, 0xff071222, Shader.TileMode.CLAMP));
    c.drawPaint(p);
    p.setShader(null);
    line(c, "S E D A N G   K U D E N G A R", bold, 28, 108, 0xffe2effe);
    int side = Math.min(art.getWidth(), art.getHeight()),
        x = (art.getWidth() - side) / 2,
        y = (art.getHeight() - side) / 2;
    RectF bounds = new RectF(151, 175, 929, 953);
    float corner = circle ? 389 : 55;
    Path clip = new Path();
    clip.addRoundRect(bounds, corner, corner, Path.Direction.CW);
    c.save();
    c.clipPath(clip);
    c.drawBitmap(art, new Rect(x, y, x + side, y + side), bounds, p);
    c.restore();
    line(c, song.optString("title"), bold, 66, 1067, Color.WHITE);
    line(c, song.optString("artist"), regular, 40, 1136, 0xffd1def2);
    p.setColor(accent);
    p.setStrokeWidth(7);
    p.setStrokeCap(Paint.Cap.ROUND);
    for (int k = 0; k < 5; k++) {
      int a = new int[] {10, 19, 27, 17, 9}[k];
      c.drawLine(418 + 13 * k, 1252 - a, 418 + 13 * k, 1252 + a, p);
    }
    TextPaint type = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    type.setTextSize(44);
    type.setTypeface(bold);
    type.setColor(accent);
    c.drawText("Bluesic", 495, 1268, type);
    return out;
  }
}
