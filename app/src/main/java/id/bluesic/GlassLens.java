package id.bluesic;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;

/** Refract only the scrolling content, never the overlay itself. */
final class GlassLens extends Drawable {
  private static final int X = 32, Y = 12;
  private final View source, target;
  private final Drawable tint;
  private final float radius;
  private final int[] a = new int[2], b = new int[2];
  private final float[] mesh = new float[(X + 1) * (Y + 1) * 2];
  private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
  private final Path clip = new Path();
  private Bitmap snapshot;
  private Canvas buffer;
  private boolean scrolling;
  private final Runnable settled = () -> {
    scrolling = false;
    invalidateSelf();
  };

  void onScroll() {
    if (!scrolling) {
      scrolling = true;
      invalidateSelf();
    }
    target.removeCallbacks(settled);
    target.postDelayed(settled,100);
  }

  GlassLens(View source, View target, Drawable tint, float radius) {
    this.source = source;
    this.target = target;
    this.tint = tint;
    this.radius = radius;
  }

  @Override protected void onBoundsChange(Rect bounds) {
    tint.setBounds(bounds);
    int w = bounds.width(), h = bounds.height();
    if (w <= 0 || h <= 0) return;
    snapshot = Bitmap.createBitmap(Math.max(1,w/5), Math.max(1,h/5), Bitmap.Config.ARGB_8888);
    buffer = new Canvas(snapshot);
    clip.reset();
    clip.addRoundRect(new RectF(bounds), radius, radius, Path.Direction.CW);
    int n = 0;
    for (int j = 0; j <= Y; j++) {
      for (int i = 0; i <= X; i++) {
        float x = w * i / (float)X, y = h * j / (float)Y;
        float dx = x - w/2f, dy = y - h/2f;
        float edge = Math.min(w/2f - Math.abs(dx), h/2f - Math.abs(dy));
        float depth = Math.min(1f, edge / radius);
        float bend = radius * .17f * (float)Math.sin(Math.PI * depth);
        mesh[n++] = x + bend * dx / (w/2f);
        mesh[n++] = y + bend * dy / (h/2f);
      }
    }
  }

  @Override public void draw(Canvas canvas) {
    if (!scrolling && snapshot != null && source.isLaidOut()) {
      source.getLocationInWindow(a);
      target.getLocationInWindow(b);
      snapshot.eraseColor(Color.TRANSPARENT);
      buffer.save();
      buffer.scale(snapshot.getWidth() / (float)getBounds().width(),
          snapshot.getHeight() / (float)getBounds().height());
      buffer.translate(a[0] - b[0] - source.getScrollX(), a[1] - b[1] - source.getScrollY());
      try {
        source.draw(buffer);
      } catch (IllegalArgumentException | IllegalStateException unsupported) {
        // Hardware-only bitmaps cannot be drawn on a software canvas.
        snapshot = null;
      } finally {
        buffer.restore();
      }
      if (snapshot != null) {
        canvas.save();
        canvas.clipPath(clip);
        canvas.drawBitmapMesh(snapshot, X, Y, mesh, 0, null, 0, paint);
        canvas.restore();
      }
    }
    tint.draw(canvas);
  }

  @Override public void setAlpha(int alpha) { tint.setAlpha(alpha); }
  @Override public void setColorFilter(ColorFilter filter) { tint.setColorFilter(filter); }
  @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
