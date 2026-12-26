package id.bluesic;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.media.*;
import android.media.audiofx.*;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.*;
import android.widget.Toast;
import org.json.*;

/** Platform audio output. Rust selects tracks and owns the listening state. */
public final class PlayerService extends Service {
  static final String CHANNEL = "music";
  final Handler handler = new Handler(Looper.getMainLooper());

  final ListeningRoom listening = new ListeningRoom(this);

  final class LocalBinder extends Binder {
    PlayerService service() {
      return PlayerService.this;
    }
  }

  final LocalBinder binder = new LocalBinder();
  MediaPlayer audio;
  AudioManager manager;
  AudioFocusRequest focus;
  Equalizer eq;
  MediaSession session;
  JSONObject song;
  Bitmap art;
  boolean ready, playing, pending, resumeOnFocus, foreground, lockLyrics;
  float speed = 1;
  int tone, style, fade;
  float pitch = 1;
  boolean duck, pan, compress, primed, blending, chained, counted;
  AudioEffect dynamics;
  PresetReverb room;
  MediaPlayer ahead;
  String prepareId = "", attempted = "";
  long anchor;
  long lastSaved;
  int resumePosition;
  private long listeningSince;
  private boolean flowChecked, retried;
  private float sleepGain = 1f;

  private String playbackProfile = "";

  void accountTime() {
    long now = SystemClock.elapsedRealtime();
    if (listeningSince > 0 && song != null && now > listeningSince && playbackProfile.equals(Core.profile()))
      Core.change("elapsed", "id", Core.id(song), "value", now - listeningSince);
    listeningSince = playing && !buffering ? now : 0;
  }

  private void extendFlow() {
    if (listening.guest || !Core.settings("experience").getBoolean("flow",true)) return;
    if (Core.run("nextUp").isNull("track")) Core.change("extendFlow");
  }

  int lyricOffset() {
    return Core.settings("timing").getInt(Core.id(song),0);
  }


  void checkpoint() {
    if (!ready || song == null || audio == null || !playbackProfile.equals(Core.profile())) return;
    int now = position();
    Core.settings("progress")
        .edit()
        .putString("for", Streams.key(Core.id(song)))
        .putInt("ms", length() - now > 3500 ? now : 0)
        .apply();
    lastSaved = SystemClock.elapsedRealtime();
  }

  int savedPosition(String id) {
    SharedPreferences prefs = Core.settings("progress");
    return Streams.key(id).equals(prefs.getString("for", "")) ? prefs.getInt("ms", 0) : 0;
  }

  void resumeSaved(JSONObject t) {
    if (t == null) return;
    startAt(t, 0);
    resumePosition = savedPosition(Core.id(t));
  }

  boolean buffering;
  int buffered;
  final Runnable timeout =
      () -> {
        if (audio != null && !ready) playbackError();
      };

  void playbackError() {
    if (!pending && !playing) {
      stopPlayer();
      return;
    }
    if (song != null && !retried && !song.optBoolean("offline")
        && (Streams.web(Core.id(song)) || song.has("stream"))) {
      retried = true;
      int resume = position();
      boolean heard = counted;
      startAt(song, 0);
      counted = heard;
      resumePosition = resume;
      return;
    }
    String message =
        Streams.web(Core.id(song)) || Core.id(song).startsWith("ytm:")
            ? "Sumber audio tidak merespons. Coba lagu lain atau periksa koneksi."
            : "Tidak bisa membaca lagu. Periksa izin musik atau pindai ulang.";
    fail(message);
  }

  void removeEffects() {
    if (room != null) {
      try {
        audio.attachAuxEffect(0);
      } catch (Exception ignored) {
      }
      room.release();
      room = null;
    }
    if (dynamics != null) {
      dynamics.release();
      dynamics = null;
    }
  }

  void effects() {
    if (audio == null || !ready) return;
    removeEffects();
    if (compress)
      try {
        dynamics = Levels.compressor(audio.getAudioSessionId());
        if (dynamics == null) throw new IllegalStateException();
      } catch (Exception e) {
        compress = false;
        if (Core.state().optBoolean("compressor")) Core.change("compressor");
        Toast.makeText(this, "Kompresor tidak tersedia pada keluaran ini.", Toast.LENGTH_SHORT)
            .show();
      }
    if (style == 2 || style == 6)
      try {
        room = Levels.space(audio, style);
      } catch (Exception e) {
        Toast.makeText(this, "Perangkat ini tidak mendukung gema.", Toast.LENGTH_SHORT).show();
      }
  }

  void cancelNext() {
    if (chained && audio != null && ready)
      try {
        audio.setNextMediaPlayer(null);
      } catch (RuntimeException ignored) {
      }
    if (ahead != null) {
      ahead.release();
      ahead = null;
    }
    prepareId = "";
    attempted = "";
    primed = blending = chained = false;
    if (ready && audio != null) volume(0, 0);
  }

  void volume(int left, int fadeLength) {
    if (!ready || audio == null) return;
    try {
      if (!pan && !blending) {
        float gain = sleepGain * (duck ? .22f : 1f);
        audio.setVolume(gain, gain);
        return;
      }
      JSONObject mix =
          Core.run(
              "gains",
              "time",
              position(),
              "remain",
              Math.max(0, left),
              "fade",
              fadeLength,
              "pan",
              pan,
              "duck",
              duck);
      audio.setVolume(sleepGain * (float) mix.optDouble("l", 1), sleepGain * (float) mix.optDouble("r", 1));
      if (blending && ahead != null)
        ahead.setVolume(sleepGain * (float) mix.optDouble("nl", 0), sleepGain * (float) mix.optDouble("nr", 0));
    } catch (RuntimeException ignored) {
    }
  }

  void wire(MediaPlayer p) {
    p.setOnErrorListener(
        (mp, what, extra) -> {
          if (mp == audio) playbackError();
          else if (mp == ahead) {
            String id = prepareId;
            cancelNext();
            attempted = id;
          }
          return true;
        });
    p.setOnCompletionListener(
        mp -> {
          if (mp == audio && ready && playing) {
            if (listening.guest) hold(true);
            else if (primed && ahead != null && (chained || blending)) promote();
            else skip("end");
          } else if (mp == ahead && blending) cancelNext();
        });
    p.setOnSeekCompleteListener(mp -> {
      if (mp == audio && pendingSeek >= 0) {
        pendingSeek = -1;
        signal();
      }
    });
    p.setOnBufferingUpdateListener(
        (mp, n) -> {
          if (mp == audio) buffered = n;
        });
    p.setOnInfoListener(
        (mp, what, extra) -> {
          if (mp == audio
              && (what == MediaPlayer.MEDIA_INFO_BUFFERING_START
                  || what == MediaPlayer.MEDIA_INFO_BUFFERING_END)) {
            buffering = what == MediaPlayer.MEDIA_INFO_BUFFERING_START;
            accountTime();
            publish();
            signal();
          }
          return false;
        });
  }

  void loadArt(MediaPlayer target, String id) {
    MediaFiles.COVERS.execute(
        () -> {
          String pic = song == null ? "" : song.optString("cover");
          Bitmap image =
              pic.isEmpty()
                  ? MediaFiles.cover(getApplicationContext(), id)
                  : YouTube.picture(pic);
          if (image == null)
            try (java.io.InputStream f =
                getAssets().open("mood" + Math.floorMod(id.hashCode(), 4) + ".webp")) {
              image = android.graphics.BitmapFactory.decodeStream(f);
            } catch (Exception ignored) {
            }
          final Bitmap cover = image;
          if (cover != null)
            handler.post(
                () -> {
                  if (target == audio) {
                    art = cover;
                    publish();
                  }
                });
        });
  }

  void promote() {
    JSONObject next = Core.change("end").optJSONObject("play");
    if (next == null || !prepareId.equals(Core.id(next))) {
      cancelNext();
      if (next != null) start(next);
      else {
        pause();
        seek(0);
      }
      return;
    }
    MediaPlayer kept = ahead;
    ahead = null;
    chained = false;
    discard();
    song = next;
    pendingSeek = -1;
    audio = kept;
    ready = true;
    art = null;
    lyric = "";
    buffered = 0;
    buffering = false;
    Core.loadLyrics(Core.id(next));
    autoLyrics(next);
    try {
      if (!audio.isPlaying()) audio.start();
      playing = counted = true;
      listeningSince = SystemClock.elapsedRealtime();
      retried = false;
      applyTone();
      effects();
      applySpeed();
      volume(0, 0);
      loadArt(audio, Core.id(next));
      Core.change("heard", "id", Core.id(next));
      publish();
      signal();
      tickClock();
    } catch (Exception e) {
      start(next);
    }
  }

  void prefetch(JSONObject next) {
    String id = Core.id(next);
    if (id.isEmpty() || (id.startsWith("ytm:") && Streams.cached(this,next)==null) || id.equals(attempted) || Core.video(next)) return;
    attempted = prepareId = id;
    try {
      MediaPlayer p = new MediaPlayer();
      ahead = p;
      p.setAudioAttributes(attributes);
      p.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
      wire(p);
      p.setOnPreparedListener(
          mp -> {
            if (mp != ahead || audio == null || !playing) return;
            primed = true;
            if (fade == 0)
              try {
                audio.setNextMediaPlayer(mp);
                chained = true;
              } catch (Exception ignored) {
              }
          });
      Streams.source(this, p, next);
      p.prepareAsync();
    } catch (Exception ignored) {
      cancelNext();
      attempted = id;
    }
  }

  int mixTick() {
    int nextDelay = pan ? 70 : 650;
    if (!playing || !ready || audio == null) return nextDelay;
    int duration = length(), pos = position(), remaining = duration - pos;
    if (!flowChecked && remaining > 0 && remaining < 18000) {
      flowChecked = true;
      extendFlow();
    }
    if (!listening.guest && fade >= 0
        && duration > 1000
        && remaining > 0
        && remaining <= (int) (speed * (fade + 13000))) {
      if (ahead == null || !primed) {
        JSONObject pick = Core.run("nextUp").optJSONObject("track");
        if (pick != null && ahead == null) prefetch(pick);
      }
      if (fade > 0) nextDelay = Math.min(nextDelay, 90);
      if (primed && ahead != null && fade > 0) {
        try {
          int period =
              (int)
                  Math.min(
                      speed * fade, Math.min(duration / 2, Math.max(0, ahead.getDuration() / 2)));
          if (remaining <= period && period > 0) {
            if (!blending) {
              ahead.setVolume(0, 0);
              ahead.start();
              blending = true;
              if (pitch != 1 || speed != 1)
                try {
                  ahead.setPlaybackParams(
                      new PlaybackParams().allowDefaults().setPitch(pitch).setSpeed(speed));
                } catch (Exception ignored) {
                }
            }
            volume(remaining, period);
            return 50;
          }
        } catch (Exception e) {
          cancelNext();
        }
      }
    }
    if (pan || sleepGain < 1f) volume(0, 0);
    return nextDelay;
  }

  long sleep;
  String lyric = "";
  Runnable listener;
  final AudioAttributes attributes =
      new AudioAttributes.Builder()
          .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
          .setUsage(AudioAttributes.USAGE_MEDIA)
          .build();
  final BroadcastReceiver unplug =
      new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
          if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(i.getAction())) pause();
        }
      };
  final Runnable shutdown =
      () -> {
        if (!playing && !pending && !listening.active()) {
          stopForeground(STOP_FOREGROUND_REMOVE);
          foreground = false;
          stopSelf();
        }
      };
  final Runnable clock =
      new Runnable() {
        public void run() {
          if ((playing || pending) && !playbackProfile.equals(Core.profile())) { stopPlayer(); return; }
          if (listeningSince > 0 && SystemClock.elapsedRealtime() - listeningSince >= 30000) accountTime();
          if (sleep > 0)
            sleepGain = PlaybackPolicy.sleepGain(sleep,System.currentTimeMillis());
          if (sleep > 0 && System.currentTimeMillis() >= sleep) {
            Core.run("timer", "until", 0);
            sleep = 0;
            pause();
            sleepGain = 1f;
            signal();
          }
          if (playing && SystemClock.elapsedRealtime() - lastSaved >= 12000) checkpoint();
          if (playing && lockLyrics) {
            String line = currentLine().optString("text");
            if (!line.equals(lyric)) {
              lyric = line;
              publish();
            }
          }
          if (playing || sleep > 0) handler.postDelayed(this, mixTick());
        }
      };

  void signal() {
    if (listener != null) listener.run();
  }

  void tickClock() {
    handler.removeCallbacks(clock);
    if (playing || sleep > 0) handler.postDelayed(clock, 350);
  }

  public IBinder onBind(Intent intent) {
    return binder;
  }

  public void onCreate() {
    super.onCreate();
    Core.init(this);
    NotificationChannel channel =
        new NotificationChannel(CHANNEL, "Kontrol lagu", NotificationManager.IMPORTANCE_LOW);
    channel.setShowBadge(false);
    getSystemService(NotificationManager.class).createNotificationChannel(channel);
    manager = getSystemService(AudioManager.class);
    focus =
        new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener(
                change -> {
                  if (change == AudioManager.AUDIOFOCUS_GAIN) {
                    duck = false;
                    volume(0, 0);
                    if (resumeOnFocus) resume();
                  } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                    duck = true;
                    volume(0, 0);
                  } else {
                    boolean shouldResume =
                        (playing || pending) && change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT;
                    if (listening.guest) listening.leave();
                    hold(!shouldResume);
                    resumeOnFocus = shouldResume;
                  }
                },
                handler)
            .build();
    if (Build.VERSION.SDK_INT >= 33)
      registerReceiver(
          unplug,
          new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
          RECEIVER_NOT_EXPORTED);
    else registerReceiver(unplug, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
    session = new MediaSession(this, "Bluesic");
    session.setSessionActivity(home(this));
    session.setCallback(
        new MediaSession.Callback() {
          public void onPlay() {
            resume();
          }

          public void onPause() {
            pause();
          }

          public void onSkipToNext() {
            skip("next");
          }

          public void onSkipToPrevious() {
            previous();
          }

          public void onSeekTo(long p) {
            seek((int) p);
          }

          public void onStop() {
            stopPlayer();
          }
        });
    updateSettings();
  }

  public int onStartCommand(Intent intent, int flags, int startId) {
    String action = intent == null ? null : intent.getAction();
    if (action != null) {
      switch (action) {
        case "play":
          toggle();
          break;
        case "next":
          skip("next");
          break;
        case "prev":
          previous();
          break;
        case "stop":
          stopPlayer();
          break;
      }
    }
    return START_NOT_STICKY;
  }

  void discard() {
    lyricRequest++;
    findingLyrics = false;
    accountTime();
    listeningSince = 0;
    flowChecked = false;
    handler.removeCallbacks(timeout);
    cancelNext();
    removeEffects();
    pendingSeek = -1;
    counted = buffering = false;
    buffered = 0;
    anchor = 0;
    resumePosition = 0;
    if (eq != null) {
      eq.release();
      eq = null;
    }
    if (audio != null) {
      audio.release();
      audio = null;
    }
    ready = playing = pending = resumeOnFocus = false;
  }

  void stopPlayer() {
    listening.leave();
    ytToken++;
    checkpoint();
    discard();
    manager.abandonAudioFocusRequest(focus);
    handler.removeCallbacks(shutdown);
    handler.removeCallbacks(clock);
    session.setActive(false);
    stopForeground(STOP_FOREGROUND_REMOVE);
    foreground = false;
    song = null;
    art = null;
    lyric = "";
    MusicWidget.update(this, null, false);
    stopSelf();
    signal();
  }

  public void onDestroy() {
    Island.hide();
    listener = null;
    stopPlayer();
    unregisterReceiver(unplug);
    session.release();
    handler.removeCallbacksAndMessages(null);
    super.onDestroy();
  }

  void fail(String message) {
    stopPlayer();
    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
  }

  void start(JSONObject s) {
    retried = false;
    if (listening.guest) listening.leave();
    startAt(s, 0);
  }

  void startAt(JSONObject s, long when) {
    if (s == null || Core.video(s)) return;
    if (Core.id(s).startsWith("ytm:") && s.optString("stream").isEmpty()
        && Streams.cached(this, s) == null) {
      resolveYt(s, when);
      return;
    }
    ytToken++;
    handler.removeCallbacks(shutdown);
    discard();
    song = s;
    playbackProfile=Core.profile();
    anchor = when;
    art = null;
    lyric = "";
    pending = true;
    String id = Core.id(s);
    Core.loadLyrics(id);
    try {
      if (!foreground) startForegroundService(new Intent(this, PlayerService.class));
      session.setActive(true);
      publish();
      MediaPlayer p = new MediaPlayer();
      audio = p;
      p.setAudioAttributes(attributes);
      p.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
      wire(p);
      p.setOnPreparedListener(
          mp -> {
            if (audio != mp) return;
            handler.removeCallbacks(timeout);
            ready = true;
            autoLyrics(s);
            applyTone();
            effects();
            if (pending) resume();
            else {
              publish();
              signal();
            }
          });
      Streams.source(this, p, s);
      p.prepareAsync();
      handler.postDelayed(timeout, 25000);
      loadArt(p, id);
      signal();
    } catch (Exception e) {
      playbackError();
    }
  }

  // Separate lyric lookups from playback URL resolution and cover downloads.
  private static final java.util.concurrent.ExecutorService LYRIC_IO =
      java.util.concurrent.Executors.newFixedThreadPool(2);
  private volatile int lyricRequest;
  boolean findingLyrics;
  int lyricRevision;

  void refreshLyrics() {
    lyricRequest++;
    findingLyrics = false;
    lyricRevision++;
    if (song != null && ready) autoLyrics(song);
    signal();
  }

  private void autoLyrics(JSONObject track) {
    String id = Core.id(track);
    String profile = Core.profile();
    if (id.isEmpty() || Core.hasLyrics(id)
        || !Core.settings("experience").getBoolean("autoLyrics", true)) return;
    boolean youtube = id.startsWith("ytm:");
    String title = track.optString("title").trim();
    String artist = track.optString("artist").trim();
    if (title.isEmpty() || title.length()>240 || artist.length()>160) return;
    if (!youtube && (!id.startsWith("content://") || LyricSearch.artist(artist).isEmpty()
        || title.equals(track.optString("origin")) || title.contains("/") || title.contains("://"))) return;
    JSONObject query = Core.obj("title",title,"artist",artist,"ms",length());
    int token = ++lyricRequest;
    findingLyrics = true;
    lyricRevision++;
    java.util.function.BooleanSupplier current = () -> token == lyricRequest
        && profile.equals(Core.profile()) && !Core.hasLyrics(id);
    java.util.concurrent.Future<String> tab = youtube ? LYRIC_IO.submit(() ->
        current.getAsBoolean() ? MediaFiles.youtubeLyrics(id, current) : "") : null;
    LYRIC_IO.execute(() -> {
      if (token != lyricRequest) return;
      LyricSearch search = new LyricSearch(query);
      for (String q : search.queries()) {
        if (!current.getAsBoolean() || search.confident()) break;
        try { search.consider(MediaFiles.versions(q)); }
        catch (Exception unavailable) { break; }
      }
      String plain = "";
      if (tab != null && !search.hasTiming() && current.getAsBoolean()) {
        try { plain = tab.get(8, java.util.concurrent.TimeUnit.SECONDS); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        catch (Exception unavailable) { /* Keep any LRCLIB text. */ }
      }
      String result = search.result(plain);
      handler.post(() -> {
        if (token != lyricRequest) return;
        findingLyrics = false;
        if (current.getAsBoolean() && id.equals(Core.id(song)) && LyricSearch.valid(result)
            && Core.settings("experience").getBoolean("autoLyrics",true)) {
          org.json.JSONArray lines = Core.run("loadLrc","data",result).optJSONArray("lines");
          if (lines != null && lines.length()>0) Core.putLyrics(id,result);
        }
        lyricRevision++;
        signal();
      });
    });
  }

  int position() {
    if (!ready || audio == null) return 0;
    try {
      return Math.max(0, audio.getCurrentPosition());
    } catch (Exception e) {
      return 0;
    }
  }

  int length() {
    if (ready && audio != null)
      try {
        return Math.max(
            song == null ? 0 : (audio.getDuration() < 1 ? song.optInt("ms") : 0),
            audio.getDuration());
      } catch (Exception ignored) {
      }
    return song == null ? 0 : song.optInt("ms");
  }

  JSONObject currentLine() {
    int ms=position()-lyricOffset();
    return ms<0?Core.obj("index",-1,"nextIn",-ms):Core.run("line","value",ms);
  }

  // Re-read the player clock after every cue and after seeks, stalls or speed changes.
  int lyricDelay(JSONObject cue) {
    if (!playing || buffering) return 150;
    if (cue.isNull("nextIn")) return 120;
    int wait = (int) Math.ceil(cue.optInt("nextIn") / Math.max(.25f, speed));
    return Math.max(16, Math.min(120, wait));
  }

  private int pendingSeek = -1;
  private long seekDeadline;

  // Keep the thumb at release while MediaPlayer still reports the old position.
  int displayPosition() {
    if (pendingSeek >= 0 && SystemClock.elapsedRealtime() < seekDeadline) return pendingSeek;
    return position();
  }

  void seek(int pos) {
    if (ready && audio != null) {
      cancelNext();
      int duration = length();
      if (duration <= 1) return;
      pendingSeek = Math.min(Math.max(0, pos), duration);
      seekDeadline = SystemClock.elapsedRealtime() + 3000;
      audio.seekTo(pendingSeek, MediaPlayer.SEEK_CLOSEST);
      publish();
      signal();
    }
  }

  void previous() {
    if (position() > 4000) seek(0);
    else skip("prev");
  }

  int ytToken;

  private void resolveYt(JSONObject item, long when) {
    int token = ++ytToken;
    discard();
    song = item;
    playbackProfile=Core.profile();
    pending = true;
    art = null;
    signal();
    MediaFiles.NETWORK.execute(
        () -> {
          try {
            int quality = Core.settings("experience").getInt("quality",0);
            android.net.ConnectivityManager network = getSystemService(android.net.ConnectivityManager.class);
            boolean metered = network == null || network.isActiveNetworkMetered();
            JSONObject found = YouTube.resolve(item, quality == 1 || (quality == 0 && metered));
            handler.post(
                () -> {
                  if (token != ytToken || !playbackProfile.equals(Core.profile())) return;
                  boolean shouldPlay = pending;
                  int saved = resumePosition;
                  startAt(found, when);
                  pending = shouldPlay;
                  resumePosition = saved;
                });
          } catch (Throwable e) {
            handler.post(
                () -> {
                  if (token == ytToken) fail("Sumber belum tersedia. Coba lagi atau pilih lagu lain.");
                });
          }
        });
  }

  void skip(String action) {
    if (listening.guest) listening.leave();
    if ("end".equals(action) || "next".equals(action)) extendFlow();
    JSONObject result = Core.change(action);
    if (result.has("play")) {
      start(result.optJSONObject("play"));
      return;
    }
    if ("end".equals(action)) {
      pause();
      seek(0);
    } else if (song == null) stopSelf();
  }

  void applySpeed() {
    if (!ready || !playing) return;
    try {
      audio.setPlaybackParams(new PlaybackParams().allowDefaults().setPitch(pitch).setSpeed(speed));
    } catch (Exception e) {
      speed = 1;
      pitch = 1;
      style = 0;
      Core.change("speed", "value", 0);
      Core.change("style", "value", 0);
      Toast.makeText(this, "Kecepatan ini tidak didukung perangkat.", Toast.LENGTH_SHORT).show();
    }
  }

  void applyTone() {
    if (!ready) return;
    if (eq != null) {
      eq.release();
      eq = null;
    }
    if (tone == 0 && style != 4) return;
    try {
      eq = new Equalizer(0, audio.getAudioSessionId());
      short bands = eq.getNumberOfBands();
      short[] range = eq.getBandLevelRange();
      JSONArray levels = Core.run("eq", "value", (int) bands).optJSONArray("levels");
      for (short k = 0; k < bands; k++)
        eq.setBandLevel(k, (short) Math.max(range[0], Math.min(range[1], levels.optInt(k))));
      eq.setEnabled(true);
    } catch (Exception ex) {
      if (eq != null) {
        eq.release();
        eq = null;
      }
      tone = 0;
      Core.change("tone", "value", 0);
      Toast.makeText(this, "Equalizer tidak tersedia untuk keluaran audio ini.", Toast.LENGTH_LONG)
          .show();
    }
  }

  void updateSettings() {
    JSONObject s = Core.state();
    JSONObject mix = Core.run("mixSettings");
    cancelNext();
    speed = (float) mix.optDouble("speed", 1);
    pitch = (float) mix.optDouble("pitch", 1);
    fade = mix.optInt("fadeMs");
    pan = mix.optBoolean("pan");
    compress = s.optBoolean("compressor");
    tone = s.optInt("tone");
    style = s.optInt("style");
    applySpeed();
    applyTone();
    effects();
    sleep = s.optLong("sleep");
    sleepGain = PlaybackPolicy.sleepGain(sleep,System.currentTimeMillis());
    volume(0, 0);
    lockLyrics = s.optBoolean("lockLyrics");
    if (!lockLyrics) lyric = "";
    if (song != null && foreground) publish();
    tickClock();
    signal();
  }

  void toggle() {
    if (playing || pending) pause();
    else resume();
  }

  void resume() {
    if (song == null) {
      JSONObject last = Core.state().optJSONObject("track");
      if (last != null) resumeSaved(last);
      else stopSelf();
      return;
    }
    if (!ready) {
      pending = true;
      return;
    }
    if (playing) return;
    handler.removeCallbacks(shutdown);
    pending = false;
    resumeOnFocus = false;
    try {
      if (!foreground) {
        startForegroundService(new Intent(this, PlayerService.class));
        publish();
      }
      if (manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
        pause();
        Toast.makeText(this, "Audio sedang dipakai aplikasi lain.", Toast.LENGTH_SHORT).show();
        return;
      }
      duck = false;
      volume(0, 0);
      if (resumePosition > 0 && resumePosition < length() - 1500)
        audio.seekTo(resumePosition, MediaPlayer.SEEK_CLOSEST);
      resumePosition = 0;
      if (anchor > 0) {
        long delta = System.currentTimeMillis() - anchor;
        anchor = 0;
        if (delta > 0 && delta < length()) audio.seekTo(delta, MediaPlayer.SEEK_CLOSEST);
      }
      audio.start();
      lastSaved = SystemClock.elapsedRealtime();
      if (!counted) {
        counted = true;
        Core.change("heard", "id", Core.id(song));
      }
      playing = true;
      listeningSince = buffering ? 0 : SystemClock.elapsedRealtime();
      applySpeed();
      publish();
      tickClock();
      signal();
    } catch (Exception ex) {
      fail("Pemutaran terhenti. Buka kembali lagunya.");
    }
  }

  void pause() {
    if (listening.guest) listening.leave();
    hold(true);
  }

  void hold(boolean abandon) {
    accountTime();
    listeningSince = 0;
    checkpoint();
    cancelNext();
    resumeOnFocus = false;
    pending = false;
    if (playing && audio != null) {
      try {
        audio.pause();
      } catch (IllegalStateException ignored) {
      }
    }
    playing = false;
    if (abandon) manager.abandonAudioFocusRequest(focus);
    if (song != null) {
      publish();
      signal();
      handler.removeCallbacks(shutdown);
      handler.postDelayed(shutdown, 180000);
    }
  }

  static PendingIntent home(Context c) {
    return PendingIntent.getActivity(
        c,
        0,
        new Intent(c, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
  }

  static PendingIntent control(Context c, String action) {
    return PendingIntent.getService(
        c,
        0,
        new Intent(c, PlayerService.class).setAction(action),
        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
  }

  void publish() {
    if (song == null) return;
    String title = song.optString("title"), artist = song.optString("artist");
    String subtitle = lockLyrics && !lyric.isEmpty() ? lyric : artist;
    MediaMetadata.Builder m =
        new MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, song.optString("album"))
            .putLong(MediaMetadata.METADATA_KEY_DURATION, length());
    if (art != null) m.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art);
    session.setMetadata(m.build());
    session.setPlaybackState(
        new PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY
                    | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_PLAY_PAUSE
                    | PlaybackState.ACTION_SKIP_TO_NEXT
                    | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                    | PlaybackState.ACTION_SEEK_TO
                    | PlaybackState.ACTION_STOP)
            .setState(
                buffering && playing
                    ? PlaybackState.STATE_BUFFERING
                    : playing
                        ? PlaybackState.STATE_PLAYING
                        : (pending ? PlaybackState.STATE_BUFFERING : PlaybackState.STATE_PAUSED),
                position(),
                playing ? speed : 0)
            .build());
    Notification n =
        new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_music)
            .setContentIntent(home(this))
            .setContentTitle(title)
            .setContentText(subtitle)
            .setLargeIcon(art)
            .setStyle(
                new Notification.MediaStyle()
                    .setMediaSession(session.getSessionToken())
                    .setShowActionsInCompactView(0, 1, 2))
            .setOngoing(playing)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setDeleteIntent(control(this, "stop"))
            .addAction(android.R.drawable.ic_media_previous, "Sebelumnya", control(this, "prev"))
            .addAction(
                playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                playing ? "Jeda" : "Putar",
                control(this, "play"))
            .addAction(android.R.drawable.ic_media_next, "Berikutnya", control(this, "next"))
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel, "Berhenti", control(this, "stop"))
            .build();
    if (!foreground) {
      startForeground(26, n);
      foreground = true;
    } else getSystemService(NotificationManager.class).notify(26, n);
    MusicWidget.update(this, title, playing);
  }
}
