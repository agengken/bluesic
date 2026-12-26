package id.bluesic;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.net.Uri;
import android.view.Surface;
import android.view.TextureView;
import android.widget.Toast;

/** One muted, center-cropped local clip per track. The audio service remains independent. */
final class MotionCover extends TextureView implements TextureView.SurfaceTextureListener {
  private final Uri uri;
  private MediaPlayer player;
  private boolean ready, playing, closed;
  private Surface output;

  MotionCover(Context context, Uri uri) {
    super(context);
    this.uri = uri;
    setOpaque(false);
    setAlpha(0f);
    setSurfaceTextureListener(this);
  }

  void playing(boolean next) {
    playing = next;
    if (!ready || player == null) return;
    try {
      if (next && !player.isPlaying()) player.start();
      else if (!next && player.isPlaying()) player.pause();
    } catch (IllegalStateException e) { failed(); }
  }

  @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int w, int h) {
    if (closed) return;
    try {
      output = new Surface(texture);
      MediaPlayer p = player = new MediaPlayer();
      p.setSurface(output);
      p.setVolume(0f, 0f);
      p.setLooping(true);
      p.setOnErrorListener((mp, what, extra) -> {
        if (player == mp) failed();
        return true;
      });
      p.setOnInfoListener((mp, what, extra) -> {
        if (player == mp && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START)
          animate().alpha(1f).setDuration(260).start();
        return true;
      });
      p.setOnPreparedListener(mp -> {
        if (player != mp) return;
        crop();
        ready = true;
        playing(playing);
      });
      p.setDataSource(getContext(), uri);
      p.prepareAsync();
    } catch (Exception e) { failed(); }
  }

  private void crop() {
    if (player == null || getWidth() == 0 || getHeight() == 0) return;
    int w = player.getVideoWidth(), h = player.getVideoHeight();
    if (w <= 0 || h <= 0) return;
    float ratio = (float)w * getHeight() / h / getWidth();
    Matrix m = new Matrix();
    m.setScale(Math.max(1f, ratio), Math.max(1f, 1f/ratio), getWidth()/2f, getHeight()/2f);
    setTransform(m);
  }

  private void failed() {
    close();
    Toast.makeText(getContext(), "Sampul video gagal dibuka. Pilih file lain.", Toast.LENGTH_SHORT).show();
  }

  private void release() {
    animate().cancel();
    setAlpha(0f);
    ready = false;
    if (player != null) player.release();
    if (output != null) output.release();
    player = null;
    output = null;
  }

  void close() { closed = true; release(); }
  @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) { release(); return true; }
  @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int w, int h) { crop(); }
  @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {}
}
