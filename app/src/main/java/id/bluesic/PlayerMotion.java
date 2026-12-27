package id.bluesic;

import android.animation.ValueAnimator;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.widget.*;

/** Foreground-only animations. Android schedules frames at the display refresh rate. */
final class PlayerMotion {
  private static final PathInterpolator SETTLE = new PathInterpolator(.18f,.86f,.22f,1f);
  private ValueAnimator scroll;
  private View previous, upcoming;

  void stop() {
    if (scroll != null) scroll.cancel();
    scroll = null;
    if (Build.VERSION.SDK_INT >= 31) {
      if (previous != null) previous.setRenderEffect(null);
      if (upcoming != null) upcoming.setRenderEffect(null);
    }
    previous = upcoming = null;
  }

  void focus(MainActivity ui, LinearLayout list, int index) {
    stop();
    if (!ui.following || index < 0 || index >= list.getChildCount()) return;
    if (Build.VERSION.SDK_INT >= 31 && ui.canAnimate() && !ui.saver && list.isHardwareAccelerated()) {
      float radius = Math.max(.6f, ui.density * .55f);
      RenderEffect blur = RenderEffect.createBlurEffect(radius,radius,Shader.TileMode.CLAMP);
      previous = list.getChildAt(index-1);
      upcoming = list.getChildAt(index+1);
      if (previous != null) previous.setRenderEffect(blur);
      if (upcoming != null) upcoming.setRenderEffect(blur);
    }
    ScrollView target = ui.words;
    View line = list.getChildAt(index);
    if (ui.canAnimate()) ui.enter(line, 0, 5, 1f, 225);
    target.post(() -> {
      if (!ui.active || !ui.following || ui.words != target || ui.lastLine != index) return;
      int end = Math.max(0,Math.min(list.getHeight()-target.getHeight(),line.getTop()-target.getHeight()/3));
      int distance = Math.abs(end-target.getScrollY());
      if (!ui.canAnimate() || distance > target.getHeight() || distance <= 1) {
        target.scrollTo(0,end);
        return;
      }
      scroll = ValueAnimator.ofInt(target.getScrollY(),end);
      scroll.setInterpolator(SETTLE);
      scroll.setDuration(ui.saver ? 175 : 325);
      scroll.addUpdateListener(v -> target.scrollTo(0,(int)v.getAnimatedValue()));
      scroll.start();
    });
  }

  // Track horizontal displacement without taking vertical drags from the ScrollView.
  static void swipe(MainActivity ui, View art, FrameLayout stage, Runnable like) {
    int slop = ViewConfiguration.get(ui).getScaledTouchSlop();
    GestureDetector taps = new GestureDetector(ui, new GestureDetector.SimpleOnGestureListener() {
      @Override public boolean onDown(MotionEvent e) { return true; }
      @Override public boolean onDoubleTap(MotionEvent e) {
        if (stage.isAttachedToWindow()) like.run();
        return true;
      }
      @Override public boolean onSingleTapConfirmed(MotionEvent e) {
        if (stage.isAttachedToWindow()) art.performClick();
        return true;
      }
    });
    art.setOnTouchListener(new View.OnTouchListener() {
      float startX, startY;
      long down;
      boolean horizontal;
      @Override public boolean onTouch(View v, MotionEvent e) {
        taps.onTouchEvent(e);
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
          stage.animate().cancel();
          stage.setScaleX(1); stage.setScaleY(1); stage.setAlpha(1); stage.setTranslationX(0);
          startX=e.getRawX(); startY=e.getRawY(); down=e.getEventTime();
          horizontal=false;
          v.getParent().requestDisallowInterceptTouchEvent(true);
          return true;
        }
        float dx=e.getRawX()-startX, dy=e.getRawY()-startY;
        if (action == MotionEvent.ACTION_MOVE) {
          if (!horizontal && Math.max(Math.abs(dx),Math.abs(dy))>slop) {
            horizontal=Math.abs(dx)>Math.abs(dy);
            if (!horizontal) v.getParent().requestDisallowInterceptTouchEvent(false);
          }
          if (horizontal && ui.canAnimate()) {
            float progress=Math.min(1,Math.abs(dx)/Math.max(1f,v.getWidth()*.45f));
            stage.setTranslationX(Math.signum(dx)*v.getWidth()*.22f*progress);
            stage.setScaleX(1-.045f*progress);
            stage.setScaleY(1-.045f*progress);
          }
        }
        if (action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) {
          v.getParent().requestDisallowInterceptTouchEvent(false);
          if (ui.canAnimate())
            stage.animate().translationX(0).scaleX(1).scaleY(1).setDuration(245).setInterpolator(SETTLE).start();
          float velocity=Math.abs(dx)*1000f/Math.max(1,e.getEventTime()-down);
          if (action==MotionEvent.ACTION_UP && horizontal && Math.abs(dx)>Math.abs(dy)
              && (Math.abs(dx)>v.getWidth()*.23f || (Math.abs(dx)>ui.dp(28) && velocity>ui.dp(500)))) {
            ui.feedback(v);
            ui.swipeTrack(dx<0);
          }
          horizontal=false;
        }
        return true;
      }
    });
  }
}
