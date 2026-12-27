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
  volatile MediaPlayer audio;
  AudioManager manager;
  AudioFocusRequest focus;
  Equalizer eq;
  MediaSession session;
  JSONObject song;
  Bitmap art;
  private Bitmap notificationArt;
  boolean ready, playing, pending, resumeOnFocus, foreground, lockLyrics;
  float speed = 1;
  int tone, style, fade;
  float pitch = 1;
  boolean duck, pan, compress, primed, blending, chained, counted;
  AudioEffect dynamics;
  PresetReverb room;
  volatile MediaPlayer ahead;
  String prepareId = "", attempted = "";
  long anchor;
  long lastSaved;
  int resumePosition;
  private long listeningSince;
  private boolean flowChecked;
  private int attempts, lastGood;
  private AudioEffect nextDynamics;
  private int progressStart, preparedDuration;
  private boolean restoring;
  private final PlaybackPolicy.Scrub scrub = new PlaybackPolicy.Scrub();
  private final Runnable sendSeek = this::sendLatestSeek;
  private final Runnable seekExpired = () -> {
    if (scrub.sent >= 0) playbackError();
  };
  private boolean retryWaiting;
  private final Runnable reconnect = this::retryNow;
  private final Runnable stalled = () -> {
    if (playing && this.buffering && networkTrack()) playbackError();
  };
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


  private boolean routedToHeadphones() {
    AudioDeviceInfo route = audio.getRoutedDevice();
    return route != null && isHeadphone(route);
  }

  private boolean headphones() {
    for (AudioDeviceInfo device : manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
      if (isHeadphone(device)) return true;
    }
    return false;
  }

  private static boolean isHeadphone(AudioDeviceInfo device) {
      switch (device.getType()) {
        case AudioDeviceInfo.TYPE_WIRED_HEADSET:
        case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
        case AudioDeviceInfo.TYPE_USB_HEADSET:
        case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
        case AudioDeviceInfo.TYPE_BLE_HEADSET:
          return true;
        default: return false;
      }
  }

  void restoreInterrupted(JSONObject track) {
    if (track == null || song != null || listening.active()) return;
    SharedPreferences p = Core.settings("progress");
    int pos = savedPosition(Core.id(track));
    boolean wasPlaying = p.getBoolean("running",false);
    if (!wasPlaying || pos == 0) return;
    p.edit().putBoolean("running",false).apply();
    if (Core.settings("experience").getBoolean("resume",true)
        && PlaybackPolicy.resumeOnLaunch(wasPlaying,System.currentTimeMillis()-p.getLong("at",0),
            pos,p.getBoolean("headphones",false),headphones())) {
      resumeSaved(track);
    }
  }

  void checkpoint() { checkpoint(playing); }

  void checkpoint(boolean running) {
    if (song == null || !playbackProfile.equals(Core.profile())) return;
    if (!ready || audio == null) {
      if (!running) Core.settings("progress").edit().putBoolean("running",false).apply();
      return;
    }
    int now = displayPosition();
    Core.settings("progress")
        .edit()
        .putString("for", Streams.key(Core.id(song)))
        .putBoolean("running", running && !listening.active())
        .putBoolean("headphones", running && routedToHeadphones())
        .putLong("at", System.currentTimeMillis())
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
    int saved = savedPosition(Core.id(t));
    attempts = 0;
    failedStream = "";
    openTrack(t, 0, saved);
  }

  boolean buffering;
  int buffered;
  final Runnable timeout =
      () -> {
        if (audio != null && !ready) playbackError("Pembukaan audio terlalu lama");
      };

  String preparationLabel() {
    if (restoring) return "Melanjutkan dari " + Core.time(resumePosition) + "…";
    if (retryWaiting) return "Mencoba sambungan baru…";
    return attempts > 0 ? "Mencoba sumber lain…" : "Menyiapkan audio…";
  }

  private boolean networkTrack() {
    String id = Core.id(song);
    return song != null && (Streams.web(id) || id.startsWith("ytm:"))
        && Streams.cached(this,song) == null;
  }

  private void retryNow() {
    if (!retryWaiting || !pending || song == null || !playbackProfile.equals(Core.profile())) return;
    int saved = resumePosition;
    boolean heard = counted;
    JSONObject track = song;
    if (Core.id(track).startsWith("ytm:")) track.remove("stream");
    openTrack(track, 0, saved);
    counted = heard;
  }

  void playbackError() { playbackError("Pemutar gagal membuka audio"); }

  private void playbackError(String reason) {
    if (activeKey != null) links.remove(activeKey);
    if (song != null && song.has("stream") && Core.id(song).startsWith("ytm:"))
      failedStream = song.optString("stream");
    if (retryWaiting) return;
    if (!pending && !playing) {
      stopPlayer();
      return;
    }
    int delay = PlaybackPolicy.retryDelay(attempts);
    if (delay >= 0 && networkTrack() && !listening.guest) {
      int saved = scrub.target >= 0 ? scrub.target : (ready ? lastGood : resumePosition);
      boolean heard = counted;
      attempts++;
      ytToken++;
      discard();
      counted = heard;
      resumePosition = saved;
      pending = retryWaiting = true;
      handler.postDelayed(reconnect,delay);
      if (foreground) publish();
      signal();
      return;
    }
    String message =
        Streams.web(Core.id(song)) || Core.id(song).startsWith("ytm:")
            ? reason + ". Coba putar lagi."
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
    attachEffects();
  }

  private void attachEffects() {
    if (compress && dynamics == null)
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

  // Keep slow content providers and native player teardown off the UI thread.
  private static final java.util.concurrent.ExecutorService OPEN =
      java.util.concurrent.Executors.newFixedThreadPool(2);
  private static final java.util.concurrent.ExecutorService CLOSE =
      java.util.concurrent.Executors.newSingleThreadExecutor();
  private static final java.util.concurrent.ExecutorService PLAY =
      java.util.concurrent.Executors.newFixedThreadPool(2);
  private java.util.concurrent.Future<?> resolving;
  private YouTube.Lookup currentLookup, warming;
  private final PlaybackPolicy.Links links = new PlaybackPolicy.Links();
  private String activeKey;
  private String failedStream = "";
  private boolean checkedNext;
  private static final java.util.concurrent.ExecutorService WARM =
      java.util.concurrent.Executors.newSingleThreadExecutor();

  private boolean automaticQuality() {
    return Core.settings("experience").getInt("quality",0) != 2;
  }

  private String linkKey(JSONObject track, boolean automatic) {
    return Core.profile() + "|" + automatic + "|" + Core.id(track);
  }

  // Ownership moves from the Home screen to the player when the card is tapped.
  // Only the main looper changes the map or commits a resolved link.
  private static final class CardLink {
    final YouTube.Lookup lookup = new YouTube.Lookup();
    final java.util.concurrent.FutureTask<String> result;
    CardLink(JSONObject card, boolean automatic) {
      result = new java.util.concurrent.FutureTask<>(() ->
          lookup.run(card,automatic,false).getString("stream"));
    }
    void cancel() { lookup.cancel(); result.cancel(true); }
  }
  private final java.util.Map<String,CardLink> cards = new java.util.HashMap<>();
  private long lastCardsTime = -60000;
  private String lastCardsKey = "";

  void cancelCards() {
    for(CardLink link : cards.values()) link.cancel();
    cards.clear();
  }

  void prepareCards(JSONArray items) {
    if(items==null || playing || pending || listening.active() || items.length()==0) return;
    boolean automatic = automaticQuality();
    String group = linkKey(items.optJSONObject(0),automatic) + "|" + Core.id(items.optJSONObject(1));
    long now = SystemClock.elapsedRealtime();
    if(group.equals(lastCardsKey) && now-lastCardsTime<30000) return;
    lastCardsKey=group;
    lastCardsTime=now;
    cancelCards();
    for(int i=0;i<Math.min(2,items.length());i++) {
      JSONObject card=items.optJSONObject(i);
      if(card==null || Core.video(card) || !Core.id(card).startsWith("ytm:")) continue;
      String key=linkKey(card,automatic);
      if(cards.containsKey(key) || links.get(key,System.currentTimeMillis())!=null)continue;
      CardLink task=new CardLink(card,automatic);
      cards.put(key,task);
      handler.postDelayed(()->{
        if(cards.get(key)==task){ cards.remove(key); task.cancel(); }
      },9000);
      CARD_POOL.execute(()->{
        task.result.run();
        handler.post(()->{
          if(cards.get(key)!=task)return;
          cards.remove(key);
          try { links.put(key,task.result.get(),System.currentTimeMillis()); }
          catch(Exception ignored) { /* A later tap will request a fresh URL. */ }
        });
      });
    }
  }
  private static final java.util.concurrent.ExecutorService CARD_POOL =
      java.util.concurrent.Executors.newFixedThreadPool(2);

  private void warmNext() {
    checkedNext = true;
    JSONObject next = Core.run("nextUp").optJSONObject("track");
    if (next == null || Core.video(next) || !Core.id(next).startsWith("ytm:")
        || Streams.cached(this,next) != null || Core.id(next).equals(Core.id(song))) return;
    boolean automatic = automaticQuality();
    String key = linkKey(next, automatic);
    if (links.get(key,System.currentTimeMillis()) != null) return;
    YouTube.Lookup job = new YouTube.Lookup();
    warming = job;
    handler.postDelayed(() -> {
      if (warming == job) { warming = null; job.cancel(); }
    }, 9000);
    WARM.execute(() -> {
      try {
        String url = job.run(next,automatic,false).getString("stream");
        handler.post(() -> {
          if (warming != job) return;
          warming = null;
          links.put(key,url,System.currentTimeMillis());
        });
      } catch (Exception ignored) {
        handler.post(() -> { if (warming == job) warming = null; });
      }
    });
  }
  private final Runnable resolveTimeout = () -> {
    if (pending && resolving != null) playbackError("Pencarian audio melewati batas waktu");
  };

  private void openSource(MediaPlayer player, JSONObject track) {
    OPEN.execute(() -> {
      try {
        synchronized (player) {
          if (player != audio && player != ahead) return;
          Streams.source(this, player, track);
          if (player == audio || player == ahead) player.prepareAsync();
        }
      } catch (Exception error) {
        handler.post(() -> {
          if (audio == player) playbackError();
          else if (ahead == player) {
            cancelNext();
            attempted = Core.id(track);
          }
        });
      }
    });
  }

  private static void retire(MediaPlayer player, boolean audible) {
    CLOSE.execute(() -> {
      if (audible) {
        try { player.pause(); } catch (IllegalStateException ignored) {}
      }
      synchronized (player) { player.release(); }
    });
  }

  void cancelNext() { cancelNext(true); }

  private void cancelNext(boolean resetVolume) {
    if (warming != null) warming.cancel();
    warming = null;
    checkedNext = false;
    if (nextDynamics != null) {
      nextDynamics.release();
      nextDynamics = null;
    }
    if (chained && audio != null && ready)
      try {
        audio.setNextMediaPlayer(null);
      } catch (RuntimeException ignored) {
      }
    if (ahead != null) {
      MediaPlayer old = ahead;
      ahead = null;
      retire(old, blending || chained);
    }
    prepareId = "";
    attempted = "";
    primed = blending = chained = false;
    if (resetVolume && ready && audio != null && !buffering && !restoring && scrub.sent < 0) volume(0, 0);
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
          if (mp == audio) playbackError("Gagal membaca audio (" + what + "/" + extra + ")");
          else if (mp == ahead) {
            String id = prepareId;
            cancelNext();
            attempted = id;
          }
          return true;
        });
    p.setOnCompletionListener(
        mp -> {
          if (mp == audio && ready && playing && scrub.target < 0) {
            if (listening.guest) hold(true);
            else if (primed && ahead != null && (chained || blending)) promote();
            else skip("end");
          } else if (mp == ahead && blending) cancelNext();
        });
    p.setOnSeekCompleteListener(mp -> {
      if (mp != audio || scrub.sent < 0) return;
      handler.removeCallbacks(seekExpired);
      if (!scrub.complete()) {
        handler.removeCallbacks(sendSeek);
        handler.post(sendSeek);
        return;
      }
      if (restoring) {
        restoring = false;
        resumePosition = 0;
        if (pending) resume();
        if (mp == audio) afterPreparation(mp,song);
      } else {
        publish();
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
            handler.removeCallbacks(stalled);
            if (buffering) handler.postDelayed(stalled, 20000);

            accountTime();
            publish();
            signal();
          }
          return false;
        });
  }

  private void afterPreparation(MediaPlayer target, JSONObject track) {
    handler.post(() -> {
      if (target != audio || !ready) return;
      loadArt(target,Core.id(track));
      autoLyrics(track);
    });
  }

  void loadArt(MediaPlayer target, String id) {
    String pic = song == null ? "" : song.optString("cover");
    MediaFiles.COVERS.execute(
        () -> {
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
          if (cover == null) return;
          float ratio = Math.min(1f,320f/Math.max(cover.getWidth(),cover.getHeight()));
          Bitmap icon = Bitmap.createScaledBitmap(cover, Math.max(1,Math.round(cover.getWidth()*ratio)),
              Math.max(1,Math.round(cover.getHeight()*ratio)),true);
          handler.post(
                () -> {
                  if (target == audio) {
                    notificationArt = icon;
                    art = cover;
                    publish();
                    signal();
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
    AudioEffect prepared = nextDynamics;
    nextDynamics = null;
    MediaPlayer kept = ahead;
    ahead = null;
    chained = false;
    discard();
    song = next;
    audio = kept;
    dynamics = prepared;
    ready = true;
    art = notificationArt = null;
    lyric = "";
    buffered = 0;
    buffering = false;
    Core.loadLyrics(Core.id(next));
    autoLyrics(next);
    try {
      if (!audio.isPlaying()) audio.start();
      playing = counted = true;
      listeningSince = SystemClock.elapsedRealtime();
      attempts = 0;
      progressStart = lastGood;
      lastSaved = SystemClock.elapsedRealtime() - 9000;
      applyTone();
      attachEffects();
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
    if (id.isEmpty() || id.equals(attempted) || Core.video(next)) return;
    attempted = prepareId = id;
    boolean remote = (id.startsWith("ytm:") || Streams.web(id)) && Streams.cached(this,next)==null;
    // Keep bandwidth and the decoder free for the current stream.
    if (!remote) prepareNext(next, id);
  }

  private void prepareNext(JSONObject next, String id) {
    try {
      MediaPlayer p = new MediaPlayer();
      ahead = p;
      p.setAudioAttributes(attributes);
      p.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
      wire(p);
      p.setOnPreparedListener(
          mp -> {
            if (mp != ahead || audio == null || !playing) return;
            if (compress) {
              try { nextDynamics = Levels.compressor(mp.getAudioSessionId()); }
              catch (RuntimeException unsupported) { nextDynamics = null; }
            }
            primed = true;
            if (fade == 0)
              try {
                audio.setNextMediaPlayer(mp);
                chained = true;
              } catch (Exception ignored) {
              }
          });
      openSource(p, next);
    } catch (Exception ignored) {
      cancelNext();
      attempted = id;
    }
  }

  int mixTick() {
    int nextDelay = pan ? 70 : 550;
    if (!playing || !ready || audio == null) return nextDelay;
    if (scrub.target >= 0 || buffering) return 300;
    int duration = length(), pos = position(), remaining = duration - pos;
    if (!buffering) {
      if (pos > 0) lastGood = pos;
      if (attempts > 0 && PlaybackPolicy.progressed(progressStart,pos)) attempts = 0;
    }
    if (!flowChecked && remaining > 0 && remaining < 18000) {
      flowChecked = true;
      extendFlow();
    }
    if (!listening.guest && !checkedNext && pos > 0 && remaining > 0
        && remaining <= speed * 16000) warmNext();
    if (!listening.guest && fade >= 0
        && duration > 1000
        && remaining > 0
        && remaining <= (int) (speed * (fade + 13000))) {
      if (ahead == null && attempted.isEmpty()) {
        JSONObject pick = Core.run("nextUp").optJSONObject("track");
        if (pick != null && ahead == null) prefetch(pick);
      }
      if (fade > 0 && primed && remaining <= speed*(fade+700)) nextDelay = Math.min(nextDelay, 90);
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
    cancelCards();
    handler.removeCallbacks(sendSeek);
    handler.removeCallbacks(seekExpired);
    scrub.clear();
    preparedDuration = 0;
    handler.removeCallbacks(resolveTimeout);
    if (currentLookup != null) currentLookup.cancel();
    currentLookup = null;
    activeKey = null;
    if (resolving != null) resolving.cancel(true);
    resolving = null;
    handler.removeCallbacks(reconnect);
    handler.removeCallbacks(stalled);
    retryWaiting = false;
    lastGood = 0;
    lyricRequest++;
    findingLyrics = false;
    accountTime();
    listeningSince = 0;
    flowChecked = false;
    handler.removeCallbacks(timeout);
    cancelNext(false);
    restoring = false;
    removeEffects();
    counted = buffering = false;
    buffered = 0;
    anchor = 0;
    resumePosition = 0;
    if (eq != null) {
      eq.release();
      eq = null;
    }
    if (audio != null) {
      MediaPlayer old = audio;
      audio = null;
      retire(old, playing && ready);
    }
    ready = playing = pending = resumeOnFocus = false;
  }

  void stopPlayer() {
    listening.leave();
    ytToken++;
    checkpoint(false);
    discard();
    manager.abandonAudioFocusRequest(focus);
    handler.removeCallbacks(shutdown);
    handler.removeCallbacks(clock);
    session.setActive(false);
    stopForeground(STOP_FOREGROUND_REMOVE);
    foreground = false;
    song = null;
    failedStream = "";
    art = notificationArt = null;
    lyric = "";
    MusicWidget.update(this, null, false);
    stopSelf();
    signal();
  }

  // Only removing the task from Recents ends playback. Home and screen-off keep it alive.
  @Override public void onTaskRemoved(Intent rootIntent) {
    sleep = 0;
    sleepGain = 1f;
    Core.run("timer", "until", 0);
    Island.hide();
    stopPlayer();
    super.onTaskRemoved(rootIntent);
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
    attempts = 0;
    if (listening.guest) listening.leave();
    startAt(s, 0);
  }

  void startAt(JSONObject s, long when) {
    failedStream = "";
    openTrack(s, when, 0);
  }

  // Publish the target together with the track, even for a synchronous cache hit.
  private void openTrack(JSONObject s, long when, int targetMs) {
    if (s == null || Core.video(s)) return;
    if (Core.id(s).startsWith("ytm:") && s.optString("stream").isEmpty()
        && Streams.cached(this, s) == null) {
      resolveYt(s, when, targetMs);
      return;
    }
    ytToken++;
    handler.removeCallbacks(shutdown);
    discard();
    resumePosition = targetMs;
    song = s;
    playbackProfile=Core.profile();
    anchor = when;
    art = notificationArt = null;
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
            applyTone();
            effects();
            if (pending) resume();
            else {
              publish();
              signal();
            }
            if (!restoring) afterPreparation(mp,s);
          });
      openSource(p, s);
      handler.postDelayed(timeout, s.has("stream") ? 12000 : 25000);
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
    if (scrub.target >= 0) return scrub.target;
    if (restoring || !ready || audio == null) return Math.max(0,resumePosition);
    if (buffering && playing) return lastGood;
    try {
      return Math.max(0, audio.getCurrentPosition());
    } catch (Exception e) {
      return 0;
    }
  }

  int length() {
    if (ready && audio != null && preparedDuration == 0) {
      try { preparedDuration = audio.getDuration(); }
      catch (RuntimeException ignored) { preparedDuration = -1; }
    }
    if (preparedDuration > 0) return preparedDuration;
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

  int displayPosition() { return position(); }

  void seek(int pos) {
    if (!ready || audio == null || length() <= 1) return;
    if (scrub.target < 0) cancelNext();
    lastGood = Math.min(Math.max(0,pos),length());
    progressStart = lastGood;
    scrub.request(lastGood);
    if (restoring) resumePosition = lastGood;
    handler.removeCallbacks(sendSeek);
    if (scrub.sent < 0) handler.postDelayed(sendSeek,120);
  }

  private void sendLatestSeek() {
    MediaPlayer player = audio;
    if (!ready || player == null) return;
    int target = scrub.begin();
    if (target < 0) return;
    handler.postDelayed(seekExpired,8000);
    OPEN.execute(() -> {
      try {
        synchronized (player) {
          if (audio != player) return;
          player.seekTo(target,MediaPlayer.SEEK_PREVIOUS_SYNC);
        }
      } catch (RuntimeException error) {
        handler.post(() -> {
          if (player == audio && scrub.sent == target) playbackError();
        });
      }
    });
  }

  void previous() {
    if (position() > 4000) seek(0);
    else skip("prev");
  }

  int ytToken;
  private void resolveYt(JSONObject item, long when, int targetMs) {
    int token = ++ytToken;
    boolean automatic = automaticQuality();
    String key = linkKey(item,automatic);
    CardLink picked = attempts == 0 ? cards.remove(key) : null;
    discard();
    resumePosition = targetMs;
    song = item;
    playbackProfile=Core.profile();
    pending = true;
    art = notificationArt = null;
    signal();
    handler.removeCallbacks(shutdown);
    String cached = attempts == 0 ? links.get(key,System.currentTimeMillis()) : null;
    if (cached != null) {
      if (picked != null) picked.cancel();
      try {
        JSONObject found = new JSONObject(item.toString()).put("stream",cached);
        openTrack(found,when,targetMs);
        if (audio != null && song == found) activeKey = key;
        else links.remove(key);
        return;
      } catch (org.json.JSONException invalid) { links.remove(key); }
    }
    handler.postDelayed(resolveTimeout, 9000);
    YouTube.Lookup job = picked == null || cached != null ? new YouTube.Lookup() : picked.lookup;
    currentLookup = job;
    boolean alternate = attempts == 1;
    job.failedStream = alternate ? failedStream : "";
    resolving = PLAY.submit(
        () -> {
          try {
            JSONObject found;
            if (picked != null && cached == null) {
              // The worker waits for the existing lookup, never the UI thread.
              String address = picked.result.get();
              found = new JSONObject(item.toString()).put("stream",address);
            } else found = job.run(item, automatic, alternate);
            handler.post(
                () -> {
                  if (token != ytToken || !playbackProfile.equals(Core.profile())) return;
                  currentLookup = null;
                  resolving = null;
                  handler.removeCallbacks(resolveTimeout);
                  boolean shouldPlay = pending;
                  int saved = resumePosition;
                  boolean heard = counted;
                  openTrack(found, when, saved);
                  if (song != found || audio == null) return;
                  if (audio != null && song == found) {
                    activeKey = key;
                    links.put(key,found.optString("stream"),System.currentTimeMillis());
                  }
                  counted = heard;
                  pending = shouldPlay;

                });
          } catch (Throwable e) {
            handler.post(
                () -> {
                  if (token == ytToken && playbackProfile.equals(Core.profile()))
                    playbackError("Gagal mencari audio (" + e.getClass().getSimpleName() + ")");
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
      if (retryWaiting) retryNow();
      return;
    }
    if (playing || restoring) return;
    handler.removeCallbacks(shutdown);
    int target = PlaybackPolicy.resumeTarget(resumePosition,length());
    if (target > 0) {
      pending = restoring = true;
      lastGood = target;
      try {
        scrub.request(target);
        sendLatestSeek();
        signal();
      } catch (RuntimeException error) { playbackError(); }
      return;
    }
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
      resumePosition = 0;
      if (anchor > 0) {
        long delta = System.currentTimeMillis() - anchor;
        anchor = 0;
        if (delta > 0 && delta < length()) audio.seekTo(delta, MediaPlayer.SEEK_CLOSEST);
      }
      audio.start();
      if (buffering) handler.postDelayed(stalled,20000);
      progressStart = lastGood;
      lastSaved = SystemClock.elapsedRealtime() - 9000;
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
    restoring = false;
    accountTime();
    listeningSince = 0;
    checkpoint(false);
    handler.removeCallbacks(reconnect);
    handler.removeCallbacks(stalled);
    cancelNext();
    resumeOnFocus = false;
    pending = false;
    if ((scrub.target >= 0 || buffering) && audio != null) {
      int saved = position();
      boolean heard = counted;
      discard();
      counted = heard;
      resumePosition = saved;
      retryWaiting = true;
      attempts = 0;
    } else if (playing && audio != null) {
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
    if (notificationArt != null) m.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, notificationArt);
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
            .setLargeIcon(notificationArt)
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
