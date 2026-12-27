package id.bluesic;

import android.media.MediaPlayer;
import android.media.audiofx.*;
import android.os.Build;

// The platform DSP is optional. Loading API 28 classes is deferred on Oreo.
final class Levels {
  static AudioEffect compressor(int session) {
    if (Build.VERSION.SDK_INT < 28) return null;
    return Pie.open(session);
  }

  static final class Pie {
    static AudioEffect open(int session) {
      DynamicsProcessing.Mbc mbc = new DynamicsProcessing.Mbc(true, true, 1);
      DynamicsProcessing.MbcBand band = mbc.getBand(0);
      band.setEnabled(true);
      band.setCutoffFrequency(20000f);
      band.setThreshold(-18f);
      band.setRatio(2.4f);
      band.setAttackTime(9f);
      band.setReleaseTime(260f);
      band.setKneeWidth(6f);
      band.setPostGain(3f);
      DynamicsProcessing.Limiter limiter =
          new DynamicsProcessing.Limiter(true, true, 0, 3f, 125f, 12f, -2f, 0f);
      mbc.setBand(0, band);
      DynamicsProcessing.Config config =
          new DynamicsProcessing.Config.Builder(0, 2, false, 0, true, 1, false, 0, true)
              .setMbcAllChannelsTo(mbc)
              .setLimiterAllChannelsTo(limiter)
              .build();
      DynamicsProcessing fx = new DynamicsProcessing(0, session, config);
      try {
        fx.setEnabled(true);
        return fx;
      } catch (RuntimeException e) {
        fx.release();
        throw e;
      }
    }
  }

  static PresetReverb space(MediaPlayer p, int style) {
    PresetReverb fx = new PresetReverb(0, 0);
    try {
      fx.setPreset(style == 2 ? PresetReverb.PRESET_MEDIUMHALL : PresetReverb.PRESET_LARGEHALL);
      fx.setEnabled(true);
      p.attachAuxEffect(fx.getId());
      p.setAuxEffectSendLevel(style == 2 ? .42f : .68f);
      return fx;
    } catch (RuntimeException e) {
      fx.release();
      throw e;
    }
  }
}
