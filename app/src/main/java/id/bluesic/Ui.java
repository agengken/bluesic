package id.bluesic;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.text.InputFilter;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.*;

abstract class Ui extends Activity {
  static final int FULL = -1,
      WRAP = -2,
      WHITE = 0xfff6f9ff,
      SOFT = 0xffa8b7d0,
      MUTED = 0xff8191ac,
      INK = 0xff061429;
  final Handler main = new Handler(Looper.getMainLooper());
  int bg = 0xff090f1c, panel = 0xff142137, accent = 0xff80d9ff, glow = 0xff1a395d;
  Typeface regular, bold, heavy;
  float density;
  final Map<String, Bitmap> images = new HashMap<>();
  Dialog sheet;
  boolean animations;
  private final android.view.animation.Interpolator ease =
      new android.view.animation.PathInterpolator(.2f, .86f, .22f, 1f);

  boolean canAnimate() {
    return animations && android.animation.ValueAnimator.areAnimatorsEnabled();
  }

  void enter(View v, int x, int y, float scale, int millis) {
    if (!canAnimate()) return;
    v.animate().cancel();
    v.setTranslationX(dp(x));
    v.setTranslationY(dp(y));
    v.setScaleX(scale);
    v.setScaleY(scale);
    v.setAlpha(v instanceof ViewGroup ? 1f : .78f);
    v.animate().translationX(0f).translationY(0f).alpha(1f).scaleX(1f).scaleY(1f)
        .setInterpolator(ease).setDuration(millis).start();
  }

  private android.animation.ObjectAnimator scaleTo(float scale, int duration) {
    android.animation.ObjectAnimator animator = android.animation.ObjectAnimator.ofPropertyValuesHolder(
        (Object) null, android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, scale),
        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, scale));
    animator.setInterpolator(ease);
    animator.setDuration(duration);
    return animator;
  }

  void pressFeedback(View v) {
    if (!canAnimate()) return;
    android.animation.StateListAnimator states = new android.animation.StateListAnimator();
    states.addState(new int[]{android.R.attr.state_pressed}, scaleTo(.945f, 85));
    states.addState(new int[0], scaleTo(1f, 210));
    v.setStateListAnimator(states);
  }

  protected void onCreate(Bundle b) {
    super.onCreate(b);
    Core.init(this);
    density = getResources().getDisplayMetrics().density;
    regular = font(500);
    bold = font(680);
    heavy = font(800);
    colors();
    setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
  }

  Typeface font(int w) {
    int family = Core.state().optInt("font");
    if (family != 0)
      return Typeface.create(
          family == 1 ? "sans-serif" : "serif", w >= 600 ? Typeface.BOLD : Typeface.NORMAL);
    try {
      return new Typeface.Builder(getAssets(), "manrope.ttf")
          .setFontVariationSettings("'wght' " + w)
          .setWeight(w)
          .build();
    } catch (Exception e) {
      return Typeface.create("sans-serif", w > 600 ? Typeface.BOLD : Typeface.NORMAL);
    }
  }

  void colors() {
    int theme = Core.state().optInt("theme");
    bg = new int[] {0xff090f1c, 0xff140f21, 0xff000000, 0xff191014, 0xff071513}[theme];
    glow = new int[] {0xff1b375a, 0xff42285a, 0xff000000, 0xff633143, 0xff145047}[theme];
    panel = new int[] {0xff152238, 0xff271c39, 0xff13151b, 0xff341e25, 0xff12302d}[theme];
    accent = new int[] {0xff82d9ff, 0xffdfacff, 0xffa4ebda, 0xffffafbf, 0xff73f1cb}[theme];
    getWindow().setStatusBarColor(bg);
    getWindow().setNavigationBarColor(bg);
  }

  int dp(float v) {
    return Math.round(density * v);
  }

  int width() {
    return getResources().getConfiguration().screenWidthDp;
  }

  int height() {
    return getResources().getConfiguration().screenHeightDp;
  }

  int px(int size) {
    return size < 0 ? size : dp(size);
  }

  int alpha(int color, int a) {
    return color & 0xffffff | a << 24;
  }

  void pad(View v, int x, int y) {
    v.setPadding(dp(x), dp(y), dp(x), dp(y));
  }

  LinearLayout box(boolean vertical) {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
    l.setGravity(vertical ? Gravity.START : Gravity.CENTER_VERTICAL);
    return l;
  }

  LinearLayout col() {
    return box(true);
  }

  LinearLayout row() {
    return box(false);
  }

  <T extends View> T add(LinearLayout parent, T v, int w, int h, float weight) {
    parent.addView(v, new LinearLayout.LayoutParams(px(w), px(h), weight));
    return v;
  }

  <T extends View> T add(LinearLayout parent, T v, int w, int h) {
    return add(parent, v, w, h, 0);
  }

  <T extends View> T block(LinearLayout parent, T v) {
    return add(parent, v, FULL, WRAP);
  }

  <T extends View> T flex(LinearLayout parent, T v) {
    return add(parent, v, 0, WRAP, 1);
  }

  <T extends View> T frame(FrameLayout p, T v, int w, int h, int gravity) {
    p.addView(v, new FrameLayout.LayoutParams(px(w), px(h), gravity));
    return v;
  }

  void gap(LinearLayout l, int d) {
    boolean v = l.getOrientation() == 1;
    add(l, new Space(this), v ? 1 : d, v ? d : 1);
  }

  GradientDrawable shape(int c, int r, int stroke) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(c);
    d.setCornerRadius(dp(r));
    if (stroke != 0) d.setStroke(Math.max(1, dp(.75f)), stroke);
    return d;
  }

  GradientDrawable gradient(int a, int b, int r) {
    GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {a, b});
    d.setCornerRadius(dp(r));
    return d;
  }

  /** Kaca: dasar tembus pandang, kilau di atas, dan tepi terang. */
  android.graphics.drawable.Drawable glass(int r, int base) {
    GradientDrawable shine =
        new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[] {0x30ffffff, 0x0cffffff, 0x04ffffff, 0x16ffffff});
    shine.setCornerRadius(dp(r));
    shine.setStroke(Math.max(1, dp(1)), 0x48ffffff);
    return new android.graphics.drawable.LayerDrawable(
        new android.graphics.drawable.Drawable[] {shape(base, r, 0), shine});
  }

  // A pill with opposing highlights. Draw the rim at device resolution.
  Drawable liquid(int radius, int color) {
    GradientDrawable rim = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
        new int[]{alpha(WHITE,158),alpha(WHITE,24),alpha(accent,42),alpha(WHITE,105)});
    rim.setCornerRadius(dp(radius));
    GradientDrawable inner = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
        new int[]{Color.argb(36,255,255,255),alpha(WHITE,5),alpha(accent,19)});
    inner.setCornerRadius(dp(radius-1));
    LayerDrawable result = new LayerDrawable(new Drawable[]{rim,shape(color,radius-1,0),inner});
    int edge = Math.max(1,dp(.65f));
    for(int i=1;i<=2;i++) result.setLayerInset(i,edge,edge,edge,edge);
    return result;
  }

  // Draw the moving lens below the tab labels. No screen captures or continuous animation.
  final class GlassTabs extends LinearLayout {
    final int from,to;
    final Paint shine = new Paint(Paint.ANTI_ALIAS_FLAG);
    final RectF pill = new RectF();
    float phase;
    android.animation.ValueAnimator movement;
    GlassTabs(int previous,int selected) {
      super(Ui.this);
      setOrientation(HORIZONTAL);
      setGravity(Gravity.CENTER_VERTICAL);
      from = previous < 0 ? selected : previous;
      to = selected;
      setWillNotDraw(false);
      phase = 1;
    }
    @Override protected void onAttachedToWindow() {
      super.onAttachedToWindow();
      if (to<0 || from==to || !canAnimate()) return;
      phase=0;
      movement=android.animation.ValueAnimator.ofFloat(0,1);
      movement.setInterpolator(ease);
      movement.setDuration(320);
      movement.addUpdateListener(a->{ phase=(float)a.getAnimatedValue(); invalidate(); });
      movement.start();
    }
    @Override protected void onDetachedFromWindow() {
      if(movement!=null) movement.cancel();
      super.onDetachedFromWindow();
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh) {
      if(h>0) shine.setShader(new LinearGradient(0,0,0,h,
          new int[]{alpha(WHITE,91),alpha(accent,48),alpha(accent,27),alpha(WHITE,66)},
          new float[]{0,.24f,.76f,1},Shader.TileMode.CLAMP));
    }
    @Override protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
      if(to<0 || to>=getChildCount() || from<0 || from>=getChildCount())return;
      View a=getChildAt(from), b=getChildAt(to);
      float x=a.getLeft()+(b.getLeft()-a.getLeft())*phase;
      float stretch=b.getWidth()*.10f*4*phase*(1-phase);
      pill.set(Math.max(0,x-stretch),b.getTop(),Math.min(getWidth(),x+b.getWidth()+stretch),b.getBottom());
      canvas.drawRoundRect(pill,pill.height()/2,pill.height()/2,shine);
    }
  }

  // A tiny filtered colour field keeps the album's light and dark regions.
  Drawable ambientCover(Bitmap art,int tint) {
    if(bg==Color.BLACK || art==null || art.isRecycled())return new ColorDrawable(bg);
    Bitmap sample=Bitmap.createScaledBitmap(art,6,6,true);
    BitmapDrawable field=new BitmapDrawable(getResources(),sample);
    field.setFilterBitmap(true);
    field.setGravity(Gravity.FILL);
    GradientDrawable shade=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        new int[]{alpha(bg,156),alpha(bg,102),alpha(bg,202),bg});
    GradientDrawable light=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
        new int[]{alpha(tint,22),Color.TRANSPARENT,alpha(tint,12)});
    return new LayerDrawable(new Drawable[]{field,shade,light});
  }

  void round(View v, int r) {
    v.setBackground(glass(r, (panel & 0x00ffffff) | 0xb4000000));
    v.setClipToOutline(true);
  }

  void feedback(View v) {
    if (Core.settings("experience").getBoolean("haptic",true))
      v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
  }

  void tap(View v, Runnable f) {
    v.setClickable(true);
    v.setFocusable(true);
    v.setOnClickListener(a -> { if (a instanceof ImageView) feedback(a); f.run(); });
    v.setForeground(
        new RippleDrawable(ColorStateList.valueOf(0x36ffffff), null, shape(WHITE, 18, 0)));
  }

  TextView text(String s, float sz, int color, int weight) {
    TextView t = new TextView(this);
    t.setTypeface(weight >= 8 ? heavy : weight >= 6 ? bold : regular);
    t.setTextSize(sz);
    t.setText(s);
    t.setTextColor(color);
    t.setIncludeFontPadding(false);
    t.setGravity(Gravity.CENTER_VERTICAL);
    t.setLetterSpacing(weight >= 7 ? -.025f : 0);
    return t;
  }

  TextView one(String s, float sz, int color, int weight) {
    TextView t = text(s, sz, color, weight);
    t.setSingleLine();
    t.setEllipsize(TextUtils.TruncateAt.END);
    return t;
  }

  TextView center(TextView t) {
    t.setGravity(Gravity.CENTER);
    return t;
  }

  ImageView icon(int res, int color, int size) {
    ImageView v = new ImageView(this);
    v.setScaleType(ImageView.ScaleType.FIT_CENTER);
    v.setImageResource(res);
    v.setColorFilter(color);
    v.setMinimumWidth(dp(size));
    v.setMinimumHeight(dp(size));
    return v;
  }

  ImageView button(int res, String alt, int c, int size, int target, Runnable f) {
    ImageView v = icon(res, c, target);
    v.setContentDescription(alt);
    pad(v, (target - size) / 2, (target - size) / 2);
    tap(v, f);
    pressFeedback(v);
    return v;
  }

  LinearLayout pill(int res, String label, boolean on, Runnable f) {
    LinearLayout l = row();
    l.setGravity(Gravity.CENTER);
    l.setBackground(shape(on ? accent : panel, 24, on ? 0 : 0x20ffffff));
    pad(l, 15, 0);
    int c = on ? INK : WHITE;
    if (res != 0) {
      add(l, icon(res, c, 17), 17, 17);
      gap(l, 7);
    }
    add(l, one(label, 13, c, 8), WRAP, WRAP);
    tap(l, f);
    pressFeedback(l);
    l.setMinimumHeight(dp(41));
    return l;
  }

  LinearLayout section(LinearLayout parent, String title, String more, Runnable f) {
    LinearLayout line = block(parent, row());
    flex(line, one(title, 19, WHITE, 8));
    if (f != null) {
      TextView lab = one(more, 12, accent, 7);
      add(line, lab, WRAP, 40);
      tap(lab, f);
    } else line.setMinimumHeight(dp(37));
    gap(parent, 7);
    return line;
  }

  LinearLayout rail(LinearLayout parent) {
    HorizontalScrollView h = new HorizontalScrollView(this);
    h.setHorizontalScrollBarEnabled(false);
    LinearLayout l = row();
    h.addView(l);
    block(parent, h);
    return l;
  }

  void rowEntry(LinearLayout l, int glyph, String title, String sub, Runnable f) {
    LinearLayout item = row();
    item.setMinimumHeight(dp(sub.isEmpty() ? 51 : 66));
    pad(item, 4, 5);
    ImageView i = icon(glyph, accent, 22);
    add(item, i, 24, 24);
    gap(item, 14);
    LinearLayout info = flex(item, col());
    block(info, one(title, 15, WHITE, 7));
    if (!sub.isEmpty()) {
      gap(info, 3);
      block(info, text(sub, 12, SOFT, 5));
    }
    if (f != null) {
      gap(item, 6);
      add(item, icon(R.drawable.v_chevron_right, MUTED, 16), 16, 16);
      tap(item, f);
    }
    block(l, item);
  }

  Bitmap asset(String key) {
    if (images.containsKey(key)) return images.get(key);
    try (InputStream in = getAssets().open(key)) {
      Bitmap b = BitmapFactory.decodeStream(in);
      images.put(key, b);
      return b;
    } catch (Exception ex) {
      return null;
    }
  }

  ImageView art(String key, int radius) {
    ImageView v = new ImageView(this);
    v.setScaleType(ImageView.ScaleType.CENTER_CROP);
    if (radius > 0) round(v, radius);
    v.setImageBitmap(asset(key));
    return v;
  }

  // Draw a soft backdrop only in the unused space. The original stays proportional.
  private static final class PlayerCover extends ImageView {
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect dest = new Rect();
    private Bitmap backdrop;
    PlayerCover(Context context) {
      super(context);
      setScaleType(ScaleType.FIT_CENTER);
    }
    @Override public void setImageBitmap(Bitmap image) {
      backdrop = null;
      if (image != null && image.getWidth() != image.getHeight()) {
        int side = Math.min(image.getWidth(),image.getHeight());
        int w = Math.max(1,Math.round(12f*image.getWidth()/side));
        int h = Math.max(1,Math.round(12f*image.getHeight()/side));
        backdrop = Bitmap.createScaledBitmap(image,Math.min(48,w),Math.min(48,h),true);
      }
      super.setImageBitmap(image);
    }
    @Override protected void onDraw(Canvas canvas) {
      if (backdrop != null) {
        float scale = Math.max(getWidth()/(float)backdrop.getWidth(),getHeight()/(float)backdrop.getHeight());
        int x = Math.round((getWidth()-backdrop.getWidth()*scale)*.5f);
        int y = Math.round((getHeight()-backdrop.getHeight()*scale)*.5f);
        dest.set(x,y,getWidth()-x,getHeight()-y);
        canvas.drawBitmap(backdrop,null,dest,paint);
        canvas.drawColor(0x75000000);
      }
      super.onDraw(canvas);
    }
  }

  ImageView cover(JSONObject s, int radius) { return cover(s,radius,false); }

  ImageView cover(JSONObject s, int radius, boolean full) {
    String id = Core.id(s);
    String fallback = "mood" + Math.floorMod(id.hashCode(),4) + ".webp";
    ImageView v = full ? new PlayerCover(this) : art(fallback,radius);
    if (full) {
      round(v,radius);
      v.setImageBitmap(asset(fallback));
    }
    Bitmap cached = MediaFiles.cache.get(id);
    if (cached != null) v.setImageBitmap(cached);
    else if (id.startsWith("ytm:") && !s.optString("cover").isEmpty()) {
      String url = s.optString("cover");
      YouTube.THUMBS.execute(() -> {
        Bitmap image = YouTube.thumb(url);
        if(image!=null)main.post(()->{ if(!isDestroyed() && v.getTag()==null)v.setImageBitmap(image); });
      });
    } else if (!MediaFiles.noCover.contains(id)) {
      Context app = getApplicationContext();
      MediaFiles.COVERS.execute(
          () -> {
            if (isDestroyed()) return;
            Bitmap b = MediaFiles.cover(app, id);
            if (b != null)
              main.post(
                  () -> {
                    if (!isDestroyed() && v.getTag()==null) v.setImageBitmap(b);
                  });
          });
    }
    return v;
  }

  EditText input(String hint, String val) {
    EditText ed = new EditText(this);
    ed.setTypeface(regular);
    ed.setTextSize(15);
    ed.setTextColor(WHITE);
    ed.setSingleLine(true);
    ed.setHintTextColor(SOFT);
    ed.setHint(hint);
    ed.setText(val);
    ed.setSelection(val.length());
    ed.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    ed.setBackground(shape(0x16ffffff, 18, 0x2affffff));
    pad(ed, 14, 8);
    ed.setFilters(new InputFilter[] {new InputFilter.LengthFilter(260)});
    return ed;
  }

  void hideKeys() {
    if (getCurrentFocus() != null)
      getSystemService(InputMethodManager.class)
          .hideSoftInputFromWindow(getCurrentFocus().getWindowToken(), 0);
  }

  void keyboard(EditText ed) {
    ed.requestFocus();
    ed.postDelayed(
        () ->
            getSystemService(InputMethodManager.class)
                .showSoftInput(ed, InputMethodManager.SHOW_IMPLICIT),
        180);
  }

  void toast(String s) {
    Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
  }

  void closeSheet() {
    if (sheet != null) {
      sheet.dismiss();
      sheet = null;
    }
  }

  LinearLayout sheet(String title) {
    closeSheet();
    sheet = new Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar);
    ScrollView scroll = new ScrollView(this);
    scroll.setBackground(liquid(28,alpha(panel,248)));
    scroll.setVerticalScrollBarEnabled(false);
    LinearLayout l = col();
    pad(l, 20, 16);
    scroll.addView(l);
    LinearLayout head = block(l, row());
    flex(head, one(title, 19, WHITE, 8));
    add(head, button(R.drawable.v_x, "Tutup", SOFT, 20, 42, this::closeSheet), 42, 42);
    gap(l, 6);
    sheet.setContentView(scroll);
    sheet.setCanceledOnTouchOutside(true);
    Window win = sheet.getWindow();
    win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    win.setGravity(Gravity.BOTTOM);
    win.setDimAmount(.62f);
    win.setWindowAnimations(0);
    win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    sheet.show();
    win.setLayout(dp(Math.min(520, width() - 12)), WRAP);
    enter(scroll, 0, 24, .985f, 230);
    return l;
  }

  void option(LinearLayout l, int icon, String title, String sub, Runnable f) {
    rowEntry(
        l,
        icon,
        title,
        sub,
        () -> {
          closeSheet();
          f.run();
        });
  }

  void external(String url) {
    try {
      startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
    } catch (ActivityNotFoundException e) {
      toast("Belum ada aplikasi untuk membuka tautan ini.");
    }
  }

  void share(String data) {
    try {
      startActivity(
          Intent.createChooser(
              new Intent(Intent.ACTION_SEND)
                  .setType("text/plain")
                  .putExtra(Intent.EXTRA_TEXT, data),
              "Bagikan"));
    } catch (Exception e) {
      toast("Aplikasi berbagi tidak tersedia.");
    }
  }

  protected void onDestroy() {
    closeSheet();
    main.removeCallbacksAndMessages(null);
    super.onDestroy();
  }
}
