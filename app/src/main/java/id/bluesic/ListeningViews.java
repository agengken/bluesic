package id.bluesic;

import android.graphics.*;
import android.view.View;
import android.widget.SeekBar;

/** Lightweight decorative visuals, driven by playback state and time. */
final class ListeningViews {
  static int tint(Bitmap b, int fallback) {
    if (b == null || b.isRecycled()) return fallback;
    float[] hsv = new float[3];
    float best = .06f, hue = -1;
    for (int x = 1; x < 8; x++) for (int y = 1; y < 8; y++) {
      int pixel = b.getPixel(b.getWidth()*x/8, b.getHeight()*y/8);
      Color.colorToHSV(pixel, hsv);
      float score = hsv[1]*hsv[2];
      if (score > best && Color.alpha(pixel) > 180) { hue = hsv[0]; best = score; }
    }
    if (hue < 0) return fallback;
    hsv[0] = hue; hsv[1] = .39f; hsv[2] = 1;
    return Color.HSVToColor(hsv);
  }

  static final class Wave extends SeekBar {
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    int color;
    boolean cancelled;
    Wave(Ui ui, int color) {
      super(ui);
      this.color = color;
      setProgressDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
      p.setStrokeCap(Paint.Cap.ROUND);
    }
    @Override public boolean onTouchEvent(android.view.MotionEvent event) {
      cancelled = event.getActionMasked() == android.view.MotionEvent.ACTION_CANCEL;
      return super.onTouchEvent(event);
    }

    @Override protected synchronized void onDraw(Canvas c) {
      float d = getResources().getDisplayMetrics().density;
      float w = getWidth() - getPaddingLeft() - getPaddingRight();
      int n = Math.max(1, (int) (w / (4.5f * d)));
      float cy = getHeight() / 2f;
      // Keep the shape fixed. Only the played portion follows the thumb.
      float fraction = getProgress() / (float) Math.max(1, getMax());
      boolean rtl = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
      p.setStrokeWidth(d * 2.35f);
      for (int i = 0; i < n; i++) {
        float t = (i + .5f) / n;
        float x = getPaddingLeft() + w * (rtl ? 1 - t : t);
        double pulse = Math.sin(i * .73) * Math.cos(.137 * i);
        float h = d * (2.1f + 10f * (float) Math.abs(pulse));
        p.setColor(t <= fraction ? color : 0x50ffffff);
        c.drawLine(x, cy - h, x, cy + h, p);
      }
      super.onDraw(c);
    }
  }

  static final class Skeleton extends View {
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Ui ui;
    Skeleton(Ui ui) { super(ui); this.ui=ui; setContentDescription("Memuat hasil pencarian"); }
    @Override protected void onDraw(Canvas c) {
      float d=ui.density, w=getWidth();
      boolean moving = ui.canAnimate() && hasWindowFocus();
      float phase = moving ? android.os.SystemClock.uptimeMillis()*.004f : 0;
      for (int i=0;i<4;i++) {
        float y=(i*66+7)*d;
        p.setColor(ui.accent);
        p.setAlpha(29+(int)(10*Math.sin(phase-i*.7)));
        c.drawRoundRect(0,y,50*d,y+50*d,12*d,12*d,p);
        c.drawRoundRect(65*d,y+8*d,w*(i%2==0?.87f:.74f),y+20*d,6*d,6*d,p);
        c.drawRoundRect(65*d,y+29*d,w*.55f,y+38*d,5*d,5*d,p);
      }
      if (moving && isShown()) postInvalidateDelayed(50);
    }
  }

  static final class Space extends View {
    final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    final MainActivity owner;
    final View stage;
    private long anchor;
    private int position, color;
    private Bitmap cover;
    private Shader halo;
    private float oldX, oldY, oldRadius;
    Space(MainActivity owner, View stage) {
      super(owner); this.owner=owner; this.stage=stage; color=owner.accent;
    }
    void sync(PlayerService service) {
      anchor=android.os.SystemClock.uptimeMillis();
      position=service.position();
      if (cover!=service.art) {
        cover=service.art;
        color=tint(cover,owner.accent);
        halo=null;
      }
      invalidate();
    }
    @Override protected void onDraw(Canvas c) {
      PlayerService service=owner.service;
      boolean animate = owner.active && owner.canAnimate() && !owner.saver && service!=null
          && service.playing && !service.buffering && hasWindowFocus();
      float time=owner.canAnimate() ? (position+(animate?(android.os.SystemClock.uptimeMillis()-anchor)*service.speed:0))*.001f : 0;
      float x=getWidth()*.5f,y=stage.getY()+stage.getHeight()*.5f,r=stage.getWidth()*.74f;
      c.drawColor(owner.bg == Color.BLACK ? Color.BLACK : 0xff050b19);
      ink.setStyle(Paint.Style.FILL);
      if (halo==null || oldX!=x || oldY!=y || oldRadius!=r) {
        oldX=x; oldY=y; oldRadius=r;
        halo=new RadialGradient(x,y,Math.max(1,r*1.7f),owner.alpha(color,100),Color.TRANSPARENT,Shader.TileMode.CLAMP);
      }
      ink.setAlpha(255);
      ink.setShader(halo);
      if (owner.bg != Color.BLACK) c.drawCircle(x,y,r*1.7f,ink);
      ink.setShader(null);
      ink.setStrokeCap(Paint.Cap.ROUND);
      ink.setStrokeWidth(owner.dp(2));
      for(int i=0;i<128;i++) {
        double a=2*Math.PI*i/128+time*.05;
        float dx=(float)Math.cos(a),dy=(float)Math.sin(a);
        float h=(float)(.14+.09*Math.sin(a*5+time*2)+.05*Math.sin(a*13-time*3));
        ink.setColor(i%4==0?Color.WHITE:color);
        ink.setAlpha(105+(int)(125*h/.28f));
        c.drawLine(x+dx*r*.76f,y+dy*r*.76f,x+dx*r*(.78f+h),y+dy*r*(.78f+h),ink);
      }
      if (animate) postInvalidateOnAnimation();
    }
  }
}
