package id.bluesic;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.text.InputFilter;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

public final class MainActivity extends Ui {
  static final int PERMISSION = 11,
      PICK = 12,
      LRC = 13,
      IMPORT = 14,
      POSTER = 15,
      EXPORT = 16,
      PHOTO = 17;
  static final int QR = 18;
  static final String[] THEMES = {"Samudra", "Lavender", "Hitam OLED", "Rosela", "Rimba"};
  static final String[] TONES = {"Asli", "Bass", "Vokal", "Jernih", "Dinamis"};
  static final String[] RATES = {"1×", "0,75×", "0,9×", "1,1×", "1,25×", "1,5×"};
  static final String[] STYLES = {
    "Normal", "Lebih cepat", "Pelan + gema", "Nightcore", "Lo-fi", "Stereo 8D", "Konser"
  };
  static final String[] FADE = {
    "Sambung tanpa jeda", "Biasa", "Crossfade 2 detik", "Crossfade 4 detik", "Crossfade 7 detik"
  };
  static final String[] FONTS = {"Manrope", "Standar Android", "Serif"};
  String importName = "", exportText = "";
  Bitmap poster;
  JSONObject posterSong;
  TextView playerSource;
  ImageView movingArt;
  MotionCover motion;
  static final int PICK_MOTION = 702;
  String motionId;
  volatile int translationJob;
  String translatedId = "";
  Map<String,String> translations = Collections.emptyMap();
  View ambience;
  private final PlayerMotion motionLyrics = new PlayerMotion();
  private boolean launchResume;
  private int themeTint;
  private String tintTrack = "";

  private void tryResume() {
    if (!launchResume || !active || scanning || service == null) return;
    launchResume = false;
    service.restoreInterrupted(Core.state().optJSONObject("track"));
  }
  int lastWord = -1;
  boolean checking;
  static final int[] THEMEC = {0xff82d9ff, 0xffdfacff, 0xffa4ebda, 0xffffafbf, 0xff73f1cb};

  static final class Route {
    String page, src, name;
    int offset, scroll;

    Route(String p, String s, String n) {
      page = p;
      src = s;
      name = n;
    }
  }

  private boolean pageTransition, newCover;
  private String drawnPage = "", drawnTrack = "";
  private int direction;
  private boolean artPlaying;
  private int tabIndex(String page) {
    return switch (page) {
      case "home" -> 0;
      case "search" -> 1;
      case "browse", "library" -> 2;
      case "stats" -> 3;
      default -> -1;
    };
  }

  Route route = new Route("home", "all", "");
  final ArrayDeque<Route> back = new ArrayDeque<>();
  PlayerService service;
  boolean bound, active, scanning, online = true, sliding, following = true;
  int netToken, lastLine = -2;
  String query = "", remoteQ = "", lyricId = "", currentId = "", lastNotice = "";
  boolean loadingLyrics;
  JSONObject state, song;
  LinearLayout body, bottom, searchList, lyricList;
  FrameLayout root;
  ScrollView viewport, words;
  TextView miniSub, elapsed, total, lyricHint;
  ProgressBar miniProgress;
  SeekBar seek;
  ImageView playKey;
  EditText searchBox;
  final ServiceConnection connection =
      new ServiceConnection() {
        public void onServiceConnected(ComponentName name, IBinder binder) {
          if (!(binder instanceof PlayerService.LocalBinder) || isDestroyed()) return;
          service = ((PlayerService.LocalBinder) binder).service();
          service.listener = MainActivity.this::onSignal;
          tryResume();
          onSignal();
        }

        public void onServiceDisconnected(ComponentName name) {
          service = null;
        }
      };
  final Runnable delayedSearch =
      () -> {
        if (page("search")) results();
      };
  final Runnable refreshClock =
      new Runnable() {
        public void run() {
          if (active) {
            progress();
            main.postDelayed(this, page("lyrics") ? 125 : 500);
          }
        }
      };

  protected void onCreate(Bundle bundle) {
    super.onCreate(bundle);
    launchResume = bundle == null && Intent.ACTION_MAIN.equals(getIntent().getAction());
    if (bundle != null) motionId = bundle.getString("motionId");
    main.postDelayed(() -> Updater.check(this), 3000);
    bound = bindService(new Intent(this, PlayerService.class), connection, BIND_AUTO_CREATE);
    draw(false);
    if (!Core.state().optBoolean("scanned") || MediaFiles.allowed(this)) scan(false);
    if (bundle == null) receive(getIntent());
  }

  @Override protected void onSaveInstanceState(Bundle bundle) {
    bundle.putString("motionId", motionId);
    super.onSaveInstanceState(bundle);
  }

  private long drawnRevision;
  private final Runnable collectionUpdated = () -> {
    if (!active || isDestroyed()) return;
    if (!Core.profile().equals(this.lastProfile) || page("settings") || page("stats") || (drawnRevision != Core.collectionRevision
        && (page("library") || page("browse") || page("home")))) draw(true);
  };

  protected void onResume() {
    super.onResume();
    active = true;
    tryResume();
    YtAccount.resume(collectionUpdated);
    if (drawnRevision != Core.collectionRevision || !Core.profile().equals(lastProfile)) collectionUpdated.run();
    refreshDownloads();
    main.removeCallbacks(refreshClock);
    refreshClock.run();
    if (lyricList != null && following) motionLyrics.focus(this, lyricList, lastLine);
    if (service != null) onSignal();
  }

  protected void onPause() {
    active = false;
    motionLyrics.stop();
    if (service != null && service.playing) service.checkpoint();
    YtAccount.pause(collectionUpdated);
    if (motion != null) motion.playing(false);
    main.removeCallbacks(downloadPoll);
    main.removeCallbacks(refreshClock);
    super.onPause();
  }

  @Override protected void onStop() {
    super.onStop();
    images.clear();
    MediaFiles.trimArtwork(saver);
  }

  @Override public void onTrimMemory(int level) {
    super.onTrimMemory(level);
    if (level >= TRIM_MEMORY_RUNNING_LOW) {
      images.clear();
      MediaFiles.trimArtwork(true);
    }
  }

  protected void onDestroy() {
    translationJob++;
    if (motion != null) motion.close();
    netToken++;
    if (service != null) service.listener = null;
    if (bound) unbindService(connection);
    super.onDestroy();
  }

  public void onConfigurationChanged(Configuration cfg) {
    super.onConfigurationChanged(cfg);
    draw(true);
  }

  boolean page(String name) {
    return route.page.equals(name);
  }

  void go(String page) {
    go(page, "all", "");
  }

  void go(String page, String src, String name) {
    hideKeys();
    closeSheet();
    if (viewport != null) route.scroll = viewport.getScrollY();
    back.push(route);
    route = new Route(page, src, name);
    draw(false);
  }

  void tab(String page) {
    hideKeys();
    closeSheet();
    back.clear();
    route = new Route(page, "all", "");
    draw(false);
  }

  public void onBackPressed() {
    if (sheet != null && sheet.isShowing()) {
      closeSheet();
      return;
    }
    hideKeys();
    if (!back.isEmpty()) {
      route = back.pop();
      draw(false);
    } else if (!page("home")) tab("home");
    else moveTaskToBack(true);
  }

  void draw(boolean keep) {
    if (isFinishing() || isDestroyed()) return;
    translationJob++;
    mixTicket++;
    if (!Core.profile().equals(this.lastProfile)) {
      boolean changed=lastProfile!=null;
      lastProfile=Core.profile();
      translatedId=""; translations=Collections.emptyMap();
      colors();
      regular=font(500);bold=font(680);heavy=font(800);
      if (changed) {
        themeTint=0; tintTrack="";
        recSeed=""; recRows=null; query=""; submitted=""; ytRows=null; ytQuery="";
        back.clear(); route=new Route("settings","all","");
        if(service!=null) {
          Runnable listener=service.listener;
          service.listener=null;
          try { service.stopPlayer(); service.updateSettings(); }
          finally { service.listener=listener; }
        }
      }
    }
    favoriteButton=null;
    lastPalette=null;
    if (motion != null) motion.close();
    motion = null;
    if (keep && viewport != null) route.scroll = viewport.getScrollY();
    drawnRevision = Core.collectionRevision;
    state = Core.state();
    song = state.optJSONObject("track");
    currentId = Core.id(song);
    if (song == null && (page("player") || page("lyrics") || page("queue"))) {
      route = new Route("home", "all", "");
      back.clear();
    }
    saver = experience().getBoolean("saver",false);
    animations = !state.optBoolean("still");
    motionLyrics.stop();
    pageTransition = !drawnPage.equals(route.page);
    newCover = !drawnTrack.equals(currentId);
    int oldTab = tabIndex(drawnPage), newTab = tabIndex(route.page);
    direction = oldTab < 0 || newTab < 0 ? 0 : Integer.compare(newTab, oldTab);
    drawnPage = route.page;
    drawnTrack = currentId;
    if (movingArt != null) movingArt.animate().cancel();
    movingArt = null;
    artPlaying = false;
    playerSource = null;
    ambience = null;
    lastWord = -1;
    miniSub = elapsed = total = lyricHint = null;
    seek = null;
    miniProgress = null;
    playKey = null;
    words = null;
    lyricList = null;
    sliding = false;
    lastLine = -2;
    searchBox = null;
    searchList = null;
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    root = new FrameLayout(this);
    root.setBackgroundColor(bg);
    setContentView(root);
    boolean full = page("player") || page("lyrics");
    GradientDrawable wash =
        new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[] {full ? glow : alpha(glow, 100), bg});
    View halo = new View(this);
    halo.setBackground(wash);
    if (full && state.optBoolean("ambient")) {
      ambience = halo;
      if (themeTint != 0) halo.setBackground(playerGradient(themeTint));
    }
    frame(root, halo, FULL, full ? Math.max(height() - 80, 350) : 340, Gravity.TOP);
    LinearLayout layout =
        frame(root, col(), Math.min(width(), 640), FULL, Gravity.CENTER_HORIZONTAL);
    viewport = new ScrollView(this);
    viewport.setVerticalScrollBarEnabled(false);
    viewport.setFillViewport(true);
    body = col();
    viewport.addView(body, new ScrollView.LayoutParams(FULL, WRAP));
    add(layout, viewport, FULL, 0, 1);
    bottom = frame(root, col(), Math.min(width(), 640), WRAP,
        Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    body.setPadding(dp(19), dp(12), dp(19), dp(16));
    bottom.setPadding(dp(13), dp(4), dp(13), dp(10));
    switch (route.page) {
      case "home":
        home();
        break;
      case "search":
        search();
        break;
      case "library":
        library();
        break;
      case "settings":
        settings();
        break;
      case "timeline":
        timeline();
        break;
      case "stats":
        stats();
        break;
      case "player":
        player();
        break;
      case "lyrics":
        lyrics();
        break;
      case "queue":
        queue();
        break;
      case "browse":
        browse();
        break;
    }
    if (!full) {
      if (song != null && !page("queue")) mini();
      if (!page("queue")) {
        navigation();
        LinearLayout controls = bottom;
        viewport.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
          for (int i = 0; i < controls.getChildCount(); i++)
            if (controls.getChildAt(i).getBackground() instanceof GlassLens lens) lens.onScroll();
        });
        // Let artwork scroll behind the controls, keeping the last row reachable.
        ScrollView list = viewport;
        list.setClipToPadding(false);
        bottom.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[] {alpha(bg, 0), alpha(bg, 150), bg}));
        bottom.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
          if (list.getPaddingBottom() != b - t) list.setPadding(0, 0, 0, b - t);
        });
      }
    } else bottom.setVisibility(View.GONE);
    if (route.scroll > 0) {
      ScrollView v = viewport;
      int y = route.scroll;
      v.post(() -> v.scrollTo(0, y));
    }
    if (pageTransition && canAnimate()) {
      if (full) enter(viewport, 0, 26, 1f, 310);
      else if (direction != 0) enter(viewport, 18 * direction, 0, 1f, 250);
      else enter(viewport, 0, 12, 1f, 235);
    }
    progress();
  }

  private int lyricRevision;

  void onSignal() {
    if (!active || isDestroyed()) return;
    if (page("lyrics") && service != null && lyricRevision != service.lyricRevision) {
      draw(false);
      return;
    }
    if (!currentId.equals(Core.id(Core.state().optJSONObject("track")))) {
      draw(false);
      return;
    }
    if (playKey != null) setPlayIcon(playKey);
    if (service != null
        && state != null
        && service.sleep == 0
        && state.optLong("sleep") > 0
        && Core.state().optLong("sleep") == 0) {
      draw(true);
      return;
    }
    if (service != null && service.song != null && !Core.id(service.song).equals(lastNotice)) {
      lastNotice = Core.id(service.song);
      if (page("lyrics")) draw(false);
    }
    progress();
  }

  void setPlayIcon(ImageView b) {
    boolean running = service != null && (service.playing || service.pending);
    b.setImageResource(running ? R.drawable.v_pause : R.drawable.v_play);
    b.setContentDescription(running ? "Jeda" : "Putar");
  }

  private GradientDrawable playerGradient(int color) {
    int[] colors = bg == Color.BLACK ? new int[]{Color.BLACK,Color.BLACK}
        : new int[]{alpha(color,124),alpha(color,50),bg};
    return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,colors);
  }

  void progress() {
    if (service == null || song == null) return;
    int t = service.song == null ? service.savedPosition(currentId) : service.displayPosition(),
        duration = service.song == null ? song.optInt("ms") : service.length();
    int part = PlaybackPolicy.scalePosition(t, duration, 1000);
    if (motion != null) motion.playing(active && service.playing && !service.buffering);
    if (miniProgress != null && miniProgress.getProgress() != part)
      miniProgress.setProgress(part, canAnimate() && Math.abs(part - miniProgress.getProgress()) < 35);
    boolean waiting = service.pending || service.buffering;
    if (playerSource != null) {
      String source;
      if (service.listening.active()) source = service.listening.guest ? "Wi-Fi · Peserta" : "Wi-Fi · Host";
      else if (waiting) source = service.reconnecting() ? "Menyambungkan kembali…" : "Menyiapkan audio…";
      else if (song.optBoolean("offline")) source = "Unduhan";
      else if (currentId.startsWith("ytm:")) source = "YouTube Music";
      else source = Streams.web(currentId) ? "Streaming" : "Di perangkat";
      if (!source.contentEquals(playerSource.getText())) playerSource.setText(source);
    }
    if (movingArt != null && canAnimate() && artPlaying != service.playing) {
      artPlaying = service.playing;
      float scale = artPlaying ? 1f : .955f;
      movingArt.animate().scaleX(scale).scaleY(scale).setDuration(260)
          .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }
    if (movingArt != null && service.art != null && currentId.equals(Core.id(service.song))
        && movingArt.getTag() != service.art) {
      movingArt.setTag(service.art);
      Drawable before = movingArt.getDrawable();
      if (canAnimate() && !saver && before != null && !(before instanceof TransitionDrawable)) {
        TransitionDrawable fadeIn = new TransitionDrawable(new Drawable[]{
            before,new BitmapDrawable(getResources(),service.art)});
        movingArt.setImageDrawable(fadeIn);
        fadeIn.startTransition(240);
      } else movingArt.setImageBitmap(service.art);
    }
    if (ambience!=null && service.art!=null && service.art!=lastPalette && currentId.equals(Core.id(service.song))) {
      lastPalette=service.art;
      int color=ListeningViews.tint(lastPalette,accent);
      boolean changed = !currentId.equals(tintTrack) || themeTint != color;
      themeTint = color;
      tintTrack = currentId;
      Drawable next = playerGradient(color);
      if (canAnimate() && !saver && changed) {
        TransitionDrawable blend = new TransitionDrawable(new Drawable[]{ambience.getBackground(),next});
        blend.setCrossFadeEnabled(true);
        ambience.setBackground(blend);
        blend.startTransition(420);
      } else ambience.setBackground(next);
      if (lyricHint != null) lyricHint.setTextColor(color);
      ambience.setTag(currentId);
      if (seek!=null) {
        seek.setProgressTintList(ColorStateList.valueOf(color));
        seek.setThumbTintList(ColorStateList.valueOf(color));
        if (seek instanceof ListeningViews.Wave wave) {
          wave.color = color;
          wave.invalidate();
        }
      }
      if (playKey!=null) playKey.setBackground(gradient(0xfff2f7ff,color,36));
    }
    if (seek != null && !sliding) {
      seek.setEnabled(duration > 1);
      int value = PlaybackPolicy.scalePosition(t, duration, seek.getMax());
      if (!(seek instanceof ListeningViews.Wave))
        seek.setSecondaryProgress(Math.max(value, service.buffered * 10));
      if (value != seek.getProgress()) seek.setProgress(value, false);
      if (!Core.time(t).contentEquals(elapsed.getText())) elapsed.setText(Core.time(t));
      if (!Core.time(duration).contentEquals(total.getText())) total.setText(Core.time(duration));
    }
    JSONObject line = service.currentLine();
    String label = line.optString("text");
    if (miniSub != null) {
      String caption = waiting ? (service.reconnecting() ? "Menyambungkan kembali…" : "Menyiapkan audio…")
          : label.isEmpty() ? song.optString("artist") : label;
      if (!caption.contentEquals(miniSub.getText())) miniSub.setText(caption);
    }
    if (lyricHint != null) {
      String caption = label.isEmpty() ? "Lihat lirik" : label;
      if (!caption.contentEquals(lyricHint.getText())) lyricHint.setText(caption);
    }
    if (lyricList != null) {
      int i = line.optInt("index", -1);
      if (i != lastLine) {
        motionLyrics.focus(this, lyricList, i);
        lastWord = -1;
        if (lastLine >= 0 && lastLine < lyricList.getChildCount()) {
          TextView old = (TextView) lyricList.getChildAt(lastLine);
          old.setText(lyricText((String)old.getTag()));
        }
        if (lastLine >= 0 && lastLine < lyricList.getChildCount())
          ((TextView) lyricList.getChildAt(lastLine)).setTextColor(SOFT);
        if (i >= 0 && i < lyricList.getChildCount()) {
          TextView match = (TextView) lyricList.getChildAt(i);
          match.setTextColor(accent);
        }
        lastLine = i;
      }
      int from = line.optInt("from", -1), to = line.optInt("to");
      int step=canAnimate()?(int)(line.optDouble("fraction")*10):10;
      if (i >= 0 && i < lyricList.getChildCount() && from >= 0 && (from != lastWord || step!=lastKaraoke)) {
        TextView word = (TextView) lyricList.getChildAt(i);
        SpannableString mark = new SpannableString(lyricText((String)word.getTag()));
        if (from < to && to <= mark.length()) {
          mark.setSpan(
              new android.text.style.ForegroundColorSpan(WHITE),
              from,
              to,
              Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
          mark.setSpan(
              new android.text.style.UnderlineSpan(), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
          int end=from+(int)Math.ceil((to-from)*step/10.0);
          if (end<to && end>from && Character.isLowSurrogate(mark.charAt(end))) end++;
          if(end>from) mark.setSpan(new android.text.style.ForegroundColorSpan(accent),from,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
          word.setText(mark);
          lastKaraoke=step;
          lastWord = from;
        }
      }
    }
  }

  void navigation() {
    LinearLayout nav = block(bottom, row());
    nav.setBackground(saver || !canAnimate() ? glass(32, alpha(panel, 222))
        : new GlassLens(viewport, nav, glass(32, alpha(panel, 166)), dp(32)));
    pad(nav, 5, 5);
    int[] icons = {
      R.drawable.v_house,
      R.drawable.v_search,
      R.drawable.v_library_big,
      R.drawable.v_chart_no_axes_column_increasing
    };
    String[] names = {"Beranda", "Cari", "Koleksi", "Rekap"},
        tabs = {"home", "search", "library", "stats"};
    for (int i = 0; i < tabs.length; i++) {
      String target = tabs[i];
      boolean on = page(target) || (i == 2 && page("browse"));
      LinearLayout wrap = add(nav, col(), 0, 51, 1);
      wrap.setGravity(Gravity.CENTER);
      wrap.setSelected(on);
      if (on) {
        wrap.setBackground(glass(25, alpha(accent, 38)));
        if (pageTransition) enter(wrap, -6 * direction, 0, .94f, 215);
      }
      add(wrap, icon(icons[i], on ? accent : SOFT, 21), 21, 21);
      gap(wrap, 2);
      add(wrap, one(names[i], 10.7f, on ? accent : SOFT, 7), WRAP, WRAP);
      tap(
          wrap,
          () -> {
            tab(target);
            if (target.equals("search")) keyboard(searchBox);
          });
    }
  }

  LinearLayout header(String name, boolean backButton) {
    LinearLayout h = block(body, row());
    if (backButton) {
      add(
          h,
          button(R.drawable.v_arrow_left, "Kembali", WHITE, 24, 44, this::onBackPressed),
          44,
          44);
      gap(h, 3);
    }
    flex(h, one(name, backButton ? 21 : 26, WHITE, 8));
    h.setMinimumHeight(dp(46));
    gap(body, 14);
    return h;
  }

  void quick(LinearLayout pair, int icon, int color, String label, String sub, Runnable click) {
    LinearLayout b = add(pair, row(), 0, 59, 1);
    b.setBackground(shape(alpha(panel, 226), 14, 0x15ffffff));
    pad(b, 11, 0);
    ImageView i = icon(icon, color, 20);
    i.setBackground(shape(alpha(color, 26), 12, 0));
    pad(i, 7, 7);
    add(b, i, 35, 35);
    gap(b, 9);
    LinearLayout cap = flex(b, col());
    block(cap, one(label, 13.7f, WHITE, 8));
    gap(cap, 1);
    block(cap, one(sub, 11.5f, SOFT, 5));
    tap(b, click);
  }

  private static final String[] DESIGNS = {"Aurora", "Piringan", "Ringkas"};
  private static final String[] QUALITY = {"Otomatis", "Hemat data", "Tertinggi"};
  private Bitmap lastPalette;
  private ImageView favoriteButton;
  private int lastKaraoke = -1;
  private int wrappedPeriod;
  private String lastProfile;

  private SharedPreferences experience() { return Core.settings("experience"); }

  private void selectPlayer(String key, String title, String[] options) {
    LinearLayout l = sheet(title);
    for (int i=0; i<options.length; i++) {
      int value=i;
      option(l, R.drawable.v_check, options[i],
          experience().getInt(key,0)==value ? "Sedang dipakai" : "", () -> {
            experience().edit().putInt(key,value).apply();
            draw(true);
          });
    }
  }

  private void toggleFeature(String key) {
    experience().edit().putBoolean(key,!experience().getBoolean(key,true)).apply();
    draw(true);
  }

  private void experienceOptions(LinearLayout l) {
    rowEntry(l, R.drawable.v_play, "Lanjutkan otomatis",
        experience().getBoolean("resume",true) ? "Lanjutkan sesi yang terputus saat aplikasi dibuka" : "Mati",
        () -> toggleFeature("resume"));
    rowEntry(l, R.drawable.v_zap, "Hemat baterai dan kuota",
        saver ? "Aktif · Streaming hemat, efek ringan" : "Mati · Ketuk untuk menghemat daya dan data",
        () -> {
          experience().edit().putBoolean("saver",!saver).apply();
          syncSettings();
        });
    if (state.optInt("hiddenCount")>0)
      rowEntry(l,R.drawable.v_refresh_cw,"Pulihkan rekomendasi",
          state.optInt("hiddenCount")+" lagu disembunyikan",()->{
            LinearLayout dialog=sheet("Pulihkan rekomendasi");
            option(dialog,R.drawable.v_check,"Tampilkan semua lagi","Hanya untuk profil ini",()->{
              Core.change("resetHidden");
              draw(true);
            });
          });
    rowEntry(l, R.drawable.v_palette, "Desain pemutar", DESIGNS[experience().getInt("design",0)],
        () -> selectPlayer("design","Desain pemutar",DESIGNS));
    rowEntry(l, R.drawable.v_audio_lines, "Kualitas streaming", saver ? "Mengikuti mode hemat" : QUALITY[experience().getInt("quality",0)],
        () -> selectPlayer("quality","Kualitas lagu berikutnya",QUALITY));
    rowEntry(l, R.drawable.v_radio, "BlueFlow · Smart Autoplay",
        experience().getBoolean("flow",true) ? "Lanjutkan dengan lagu serupa" : "Mati",
        () -> toggleFeature("flow"));
    rowEntry(l, R.drawable.v_text_quote, "Lirik otomatis",
        experience().getBoolean("autoLyrics",true)
            ? "Aktif · YouTube Music dan LRCLIB, termasuk judul dan artis lagu lokal"
            : "Mati · Ketuk untuk mencari otomatis", () -> {
          experience().edit().putBoolean("autoLyrics", !experience().getBoolean("autoLyrics",true)).apply();
          if (service != null) service.refreshLyrics();
          draw(true);
        });
    rowEntry(l, R.drawable.v_audio_waveform, "Gelombang progres",
        experience().getBoolean("wave",true) ? "Aktif" : "Mati", () -> toggleFeature("wave"));
    rowEntry(l, R.drawable.v_sparkles, "Getaran sentuhan",
        experience().getBoolean("haptic",true) ? "Ikuti pengaturan HP" : "Mati", () -> toggleFeature("haptic"));
  }

  private void personalMixes() {
    int hour=Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
    String part=hour<4 || hour>=18 ? "malam" : hour<11 ? "pagi" : hour<15 ? "siang" : "sore";
    String[] names={"Made For You","Discover Weekly","On Repeat","Musik "+part+" ini","BlueCapsule","BlueFlow"};
    String[] src={"made","weekly","repeatMix","timeMix","capsule","flow"};
    int[] tones={0xff255077,0xff534585,0xff824662,0xff166260,0xff755134,0xff26548d};
    LinearLayout cards=rail(body);
    int ticket = ++mixTicket;
    MediaFiles.DISK.execute(() -> {
      JSONObject[] previews=new JSONObject[src.length];
      for (int i=0;i<src.length;i++) {
        if (ticket != mixTicket || isDestroyed()) return;
        previews[i]=Core.run("browse","src",src[i],"limit",1);
      }
      main.post(() -> {
        if(ticket!=mixTicket || !page("home") || isDestroyed()) return;
        renderMixes(cards,src,names,tones,previews);
      });
    });
  }

  private volatile int mixTicket;
  private void renderMixes(LinearLayout cards,String[] src,String[] names,int[] tones,JSONObject[] previews) {
    int shown=0;
    for(int i=0;i<src.length;i++) {
      String key=src[i], name=names[i];
      JSONObject data=previews[i];
      int n=data.optInt("total");
      if(n==0) continue;
      if(shown++>0) gap(cards,10);
      LinearLayout card=add(cards,col(),158,165);
      pad(card,12,12);
      card.setBackground(gradient(tones[i],panel,20));
      LinearLayout title=block(card,row());
      add(title,cover(data.optJSONArray("items").optJSONObject(0),13),62,62);
      flex(title,new Space(this));
      add(title,button(R.drawable.v_circle_play,"Putar "+name,WHITE,28,44,
          ()->play(key,"","","",false)),44,44);
      gap(card,13);
      block(card,one(name,15,WHITE,8));
      gap(card,4);
      block(card,one(n+" lagu",12,SOFT,6));
      tap(card,()->go("browse",key,name));
    }
    if(shown>0) cards.setPadding(0,0,0,dp(18));
  }

  private void mood(int index, JSONArray item) {
    String key="mood"+index;
    int size=Core.run("browse","src",key,"limit",1).optInt("total");
    LinearLayout l=sheet("BlueMood · "+item.optString(0));
    if(size>0) option(l,R.drawable.v_headphones,"Dari koleksimu",size+" lagu cocok",
        ()->go("browse",key,item.optString(0)));
    else block(l,text("Belum ada judul, artis, atau album yang cocok di koleksi.",13,SOFT,5));
    option(l,R.drawable.v_globe,"Cari online",item.optString(1),()->searchOnline(item.optString(1)));
  }

  private void swipeMini(View v) {
    GestureDetector detector=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
      @Override public boolean onDown(MotionEvent e){return true;}
      @Override public boolean onSingleTapUp(MotionEvent e){return v.performClick();}
      @Override public boolean onFling(MotionEvent a,MotionEvent b,float vx,float vy){
        if(a==null || Math.abs(vx)<=Math.abs(vy) || Math.abs(b.getX()-a.getX())<dp(42))return false;
        feedback(v);
        swipeTrack(vx<0);
        return true;
      }
    });
    v.setOnTouchListener((view,event)->detector.onTouchEvent(event));
  }

  private void heart(FrameLayout stage) {
    if(!song.optBoolean("liked")) {
      Core.change("like","id",currentId);
      song=Core.state().optJSONObject("track");
      if(favoriteButton!=null) {
        favoriteButton.setImageResource(R.drawable.v_love);
        favoriteButton.setColorFilter(0xffff90b6);
        favoriteButton.setContentDescription("Lepas favorit");
      }
    }
    feedback(stage);
    if(!canAnimate()){ toast("Tersimpan di favorit"); return; }
    ImageView love=frame(stage,icon(R.drawable.v_love,0xffff88ae,80),80,80,Gravity.CENTER);
    love.setElevation(dp(14));
    love.setScaleX(.45f); love.setScaleY(.45f);
    love.animate().scaleX(1.14f).scaleY(1.14f).setDuration(190).withEndAction(()->
        love.animate().translationY(-dp(22)).alpha(0).setDuration(320)
            .withEndAction(()->stage.removeView(love)).start()).start();
  }

  private void adjustTiming() {
    String id=service != null && service.song != null ? Core.id(service.song) : currentId;
    SharedPreferences timing=Core.settings("timing");
    LinearLayout l=sheet("Waktu lirik");
    TextView label=block(l,center(text("",19,accent,8)));
    int[] offset={timing.getInt(id,0)};
    Runnable update=()->{
      if (service == null || !id.equals(Core.id(service.song))) { closeSheet(); return; }
      label.setText((offset[0]>0?"+":"")+offset[0]+" ms");
      timing.edit().putInt(id,offset[0]).apply();
      lastLine=-2;
      progress();
    };
    label.setText(offset[0]+" ms");
    rowEntry(l,R.drawable.v_skip_back,"Lebih awal","−100 ms",()->{
      offset[0]=Math.max(-15000,offset[0]-100); update.run();
    });
    rowEntry(l,R.drawable.v_skip_forward,"Lebih lambat","+100 ms",()->{
      offset[0]=Math.min(15000,offset[0]+100); update.run();
    });
    rowEntry(l,R.drawable.v_skip_back,"Lebih awal 1 detik","",()->{
      offset[0]=Math.max(-15000,offset[0]-1000); update.run();
    });
    rowEntry(l,R.drawable.v_skip_forward,"Lebih lambat 1 detik","",()->{
      offset[0]=Math.min(15000,offset[0]+1000); update.run();
    });
    rowEntry(l,R.drawable.v_refresh_cw,"Atur ulang","Hanya untuk lagu ini",()->{offset[0]=0;update.run();});
  }

  private String durationText(long ms) {
    long seconds=ms/1000;
    if(seconds<60)return seconds+" detik";
    return (seconds>=3600 ? seconds/3600+" jam " : "")+(seconds/60)%60+" menit";
  }

  private void profileCard() {
    SharedPreferences prefs=YtAccount.prefs(this);
    LinearLayout who=block(body,row());
    ImageView pic=add(who,art("icon.png",28),56,56);
    String url=prefs.getString("photo","");
    if(url.startsWith("https://")) YouTube.THUMBS.execute(()->{
      Bitmap image=YouTube.thumb(url);
      if(image!=null)main.post(()->{ if(pic.isAttachedToWindow())pic.setImageBitmap(image); });
    });
    gap(who,12);
    LinearLayout text=flex(who,col());
    block(text,one(prefs.getString("display","Pendengar Bluesic"),19,WHITE,8));
    block(text,one(YtAccount.status(this),12,SOFT,5));
    tap(who,()->YtAccount.menu(this,()->draw(true)));
    gap(body,18);
  }

  private void timeline() {
    header("Riwayat putar",true);
    JSONObject data=Core.run("timeline","offset",route.offset);
    JSONArray rows=data.optJSONArray("items");
    if(rows.length()==0) {
      block(body,text("Riwayat bertanggal akan muncul setelah kamu memutar lagu.",14,SOFT,5));
      showList(body,"recent","","",0);
      return;
    }
    java.text.SimpleDateFormat date=new java.text.SimpleDateFormat("dd MMM · HH:mm",new Locale("id","ID"));
    for(int i=0;i<rows.length();i++) {
      JSONObject r=rows.optJSONObject(i);
      rowEntry(body,R.drawable.v_history,r.optString("title"),r.optString("artist")+" · "
          +date.format(new Date(r.optLong("at")))+(r.optBoolean("available")?"":" · Tidak tersedia"),
          r.optBoolean("available")?()->play("everything","","",Core.id(r),false):null);
    }
    if(route.offset>0)rowEntry(body,R.drawable.v_arrow_left,"Lebih baru","",()->{ route.offset-=40;draw(false); });
    if(route.offset+40<data.optInt("total"))rowEntry(body,R.drawable.v_history,"Lebih lama","",()->{ route.offset+=40;draw(false); });
  }

  private String topName(JSONObject data,String key) {
    JSONArray first=data.optJSONArray(key).optJSONArray(0);
    return first==null?"—":first.optString(0);
  }

  private void recapCard() {
    Calendar date=Calendar.getInstance();
    int year=date.get(Calendar.YEAR),month=year*100+date.get(Calendar.MONTH)+1;
    int period=wrappedPeriod==0?month:wrappedPeriod;
    JSONObject data=Core.run("wrapped","value",period);
    String title=period<10000?""+period:String.format(Locale.ROOT,"%02d / %d",period%100,period/100);
    String artist=topName(data,"artists"),best=topName(data,"songs"),time=durationText(data.optLong("ms"));
    section(body,"Bluesic Wrapped","Bagikan",()->{
      LinearLayout l=sheet("Bluesic Wrapped · "+title);
      option(l,R.drawable.v_share_2,"Bagikan rekap","Kirim sebagai teks",()->share(
          "Bluesic Wrapped · "+title+"\n"+time+" · "+data.optInt("starts")+" pemutaran\nArtis teratas · "+artist+"\nLagu teratas · "+best));
      option(l,R.drawable.v_image,"Simpan kartu PNG","1080 × 1350",()->{
        poster=Bitmap.createBitmap(1080,1350,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(poster);
        Paint p=new Paint();
        p.setShader(new LinearGradient(0,0,960,1350,glow,bg,Shader.TileMode.CLAMP));
        c.drawPaint(p);
        p.setShader(null);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(6);
        for(int i=0;i<9;i++){p.setColor(alpha(accent,45+i*18));c.drawCircle(540,475,106+24*i,p);}
        Poster.line(c,"BLUESIC   /   WRAPPED",heavy,46,118,WHITE);
        Poster.line(c,title,bold,35,178,accent);
        Poster.line(c,time,heavy,63,495,WHITE);
        Poster.line(c,"ARTIS TERATAS",bold,30,875,accent);
        Poster.line(c,artist,heavy,64,966,WHITE);
        Poster.line(c,"LAGU TERATAS",bold,30,1090,accent);
        Poster.line(c,best,heavy,46,1167,WHITE);
        Poster.line(c,data.optInt("starts")+" pemutaran",regular,34,1280,SOFT);
        saveAs(POSTER,"image/png","Bluesic-Wrapped-"+period+".png");
      });
    });
    LinearLayout choices=rail(body);
    date.add(Calendar.MONTH,-1);
    int previous=date.get(Calendar.YEAR)*100+date.get(Calendar.MONTH)+1;
    for(int v:new int[]{month,previous,year,year-1}){
      add(choices,pill(0,v==month?"Bulan ini":v==previous?"Bulan lalu":""+v,v==period,
          ()->{wrappedPeriod=v;draw(true);}),WRAP,40);
      gap(choices,8);
    }
    gap(body,12);
    LinearLayout box=block(body,col());pad(box,17,17);box.setBackground(gradient(glow,panel,22));
    block(box,one(title+"    /    "+data.optInt("starts")+" pemutaran",12,accent,7));
    gap(box,7);block(box,text(time,25,WHITE,8));
    gap(box,8);block(box,text("Lagu teratas  ·  "+best,14,SOFT,6));
    JSONArray top=data.optJSONArray("artists");
    for(int i=0;i<Math.min(3,top.length());i++){
      JSONArray a=top.optJSONArray(i);
      gap(box,7);block(box,one((i+1)+"   "+a.optString(0)+"   ·   "+durationText(a.optLong(1)),14,WHITE,7));
    }
    if(top.length()==0)block(box,text("Artis favorit muncul setelah kamu mendengarkan musik.",13,SOFT,5));
    gap(body,13);
    block(body,text("Total waktu dengar  ·  "+durationText(data.optLong("total")),14,accent,7));
    gap(body,14);
    section(body,"Lencana",null,null);
    LinearLayout badges=rail(body);
    String[] labels={"Putaran pertama","100 putaran","10 jam musik","7 hari beruntun"};
    boolean[] unlocked={state.optInt("plays")>0,state.optInt("plays")>=100,data.optLong("total")>=36000000,
        state.optInt("streak")>=7};
    for(int i=0;i<labels.length;i++){
      TextView badge=one((unlocked[i]?"★  ":"○  ")+labels[i],13,unlocked[i]?accent:SOFT,7);
      pad(badge,13,6);badge.setBackground(shape(alpha(unlocked[i]?accent:SOFT,28),18,0));
      add(badges,badge,WRAP,38);gap(badges,7);
    }
    gap(body,18);
  }

  JSONObject homeModel() {
    return Core.run("home", "value", Calendar.getInstance().get(Calendar.HOUR_OF_DAY));
  }

  void home() {
    JSONObject model = homeModel();
    LinearLayout top = block(body, row());
    add(top, art("icon.png", 16), 43, 43);
    gap(top, 10);
    LinearLayout welcome = flex(top, col());
    block(welcome, one(model.optString("greeting"), 11.5f, SOFT, 6));
    block(welcome, one("Bluesic", 23, WHITE, 8));
    add(
        top,
        button(
            R.drawable.v_history,
            "Riwayat",
            WHITE,
            21,
            43,
            () -> go("timeline")),
        43,
        43);
    add(
        top,
        button(R.drawable.v_settings, "Pengaturan", WHITE, 21, 43, () -> go("settings")),
        43,
        43);
    gap(body, 16);
    JSONArray shortcuts = model.optJSONArray("shortcuts");
    int[] symbols = {
      R.drawable.v_love,
      R.drawable.v_arrow_down_to_line,
      R.drawable.v_list_music,
      R.drawable.v_headphones
    };
    int[] colors = {0xfff99ac8, 0xff7eeac5, 0xffb5a0ff, accent};
    for (int j = 0; j < 4; j += 2) {
      LinearLayout pair = block(body, row());
      for (int i = j; i < j + 2; i++) {
        JSONArray item = shortcuts.optJSONArray(i);
        String src = item.optString(0);
        int count = item.optInt(2);
        if (i > j) gap(pair, 8);
        quick(
            pair,
            symbols[i],
            colors[i],
            item.optString(1),
            count + (i == 2 ? " playlist" : " lagu"),
            () -> {
              if (src.equals("all") && count == 0) requestMusic();
              else go("library", src, "");
            });
      }
      gap(body, 8);
    }
    gap(body, 10);
    int count = model.optInt("mix");
    int w = Math.min(width(), 640) - 38;
    FrameLayout hero =
        add(body, new FrameLayout(this), FULL, Math.max(148, Math.min(204, (int) (w * .46))));
    round(hero, 20);
    frame(hero, art("sea.webp", 0), FULL, FULL, Gravity.CENTER);
    View shade = new View(this);
    shade.setBackground(
        new GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            new int[] {0xeb07162c, 0x8a0e2347, 0x06081627}));
    frame(hero, shade, FULL, FULL, Gravity.CENTER);
    LinearLayout info = frame(hero, col(), FULL, FULL, Gravity.CENTER_VERTICAL);
    pad(info, 17, 10);
    info.setGravity(Gravity.CENTER_VERTICAL);
    LinearLayout tag = block(info, row());
    add(tag, icon(R.drawable.v_audio_lines, 0xff96f3fe, 16), 16, 16);
    gap(tag, 6);
    TextView title = one(count > 0 ? "PILIHAN HARI INI" : "JELAJAH MUSIK", 10.2f, 0xffc0f5ff, 8);
    title.setLetterSpacing(.13f);
    add(tag, title, WRAP, WRAP);
    gap(info, 5);
    block(info, one(count > 0 ? "Mix harianmu" : "Temukan iramamu", w < 330 ? 22 : 26, WHITE, 8));
    gap(info, 4);
    block(
        info,
        one(
            count > 0 ? count + " lagu dari koleksimu" : "Cari audio atau pilih file di HP",
            12,
            0xffe0f1ff,
            5));
    gap(info, 13);
    Runnable run =
        count > 0
            ? () -> play("daily", "", "", "", false)
            : () -> {
              online = true;
              query = "";
              tab("search");
            };
    LinearLayout action =
        pill(
            count > 0 ? R.drawable.v_play : R.drawable.v_search,
            count > 0 ? "Putar mix" : "Cari musik",
            true,
            run);
    add(info, action, WRAP, 40);
    tap(hero, count > 0 ? () -> go("browse", "daily", "Mix harianmu") : run);
    gap(body, 17);
    JSONArray recent = model.optJSONArray("recent");
    if (recent.length() > 0) albumRail("Dengarkan lagi", recent, false);
    personalMixes();
    if (!saver) recommendations(body);
    moods(body);
    JSONArray albums = model.optJSONArray("albums");
    if (albums.length() > 0) albumRail("Album di HP", albums, true);
    if (state.optInt("count") > 0) {
      section(body, "Dari perangkatmu", "Semua", () -> tab("library"));
      drawSongs(
          body,
          Core.run("browse", "src", "all", "limit", 4).optJSONArray("items"),
          "all",
          "",
          "",
          0);
    } else {
      rowEntry(
          body,
          R.drawable.v_folder_open,
          "Pilih file musik",
          "Dari HP atau penyimpanan awan",
          this::pickAudio);
      rowEntry(
          body,
          R.drawable.v_link,
          "Tambahkan tautan audio",
          "Putar file musik lewat HTTPS",
          () -> streamDialog(""));
    }
    gap(body, 12);
    LinearLayout recap = block(body, row());
    recap.setBackground(gradient(panel, glow, 19));
    pad(recap, 16, 15);
    add(recap, icon(R.drawable.v_flame, 0xffffbd8d, 26), 26, 26);
    gap(recap, 13);
    LinearLayout txt = flex(recap, col());
    block(txt, one("Rekap musikmu", 16, WHITE, 8));
    gap(txt, 3);
    block(
        txt,
        one(
            state.optInt("streak")
                + " hari beruntun  ·  "
                + state.optInt("month")
                + " kali dalam 30 hari",
            11.5f,
            SOFT,
            6));
    add(recap, icon(R.drawable.v_chevron_right, accent, 20), 20, 20);
    tap(recap, () -> go("stats"));
  }

  void albumRail(String title, JSONArray items, boolean albums) {
    section(
        body,
        title,
        "Semua",
        () -> {
          if (albums) go("library", "album", "");
          else go("browse", "recent", "Riwayat");
        });
    LinearLayout h = rail(body);
    int size = Math.min(165, Math.max(114, (int) (width() * .35f)));
    for (int i = 0; i < items.length(); i++) {
      JSONObject t = items.optJSONObject(i);
      if (t == null) continue;
      LinearLayout card = add(h, col(), size, WRAP);
      add(card, cover(t, 14), size, size);
      gap(card, 7);
      block(card, one(t.optString(albums ? "album" : "title"), 13.7f, WHITE, 8));
      gap(card, 2);
      block(card, one(t.optString("artist"), 11.5f, SOFT, 5));
      tap(
          card,
          () -> {
            if (albums) go("browse", "album", t.optString("album"));
            else play("recent", "", "", Core.id(t), false);
          });
      card.setOnLongClickListener(
          v -> {
            songMenu(t, "recent", "");
            return true;
          });
      gap(h, 12);
    }
    gap(body, 19);
  }

  void searchOnline(String value) {
    online = true;
    query = value;
    if (page("search")) draw(false);
    else go("search");
    if (!value.isEmpty()) submit();
  }

  org.json.JSONArray recRows;
  String recSeed = "";

  void recommendations(LinearLayout parent) {
    String seed = "";
    JSONArray recent =
        Core.run("browse", "src", "recent", "offset", 0, "limit", 60).optJSONArray("items");
    for (int i = 0; recent != null && i < recent.length() && seed.isEmpty(); i++) {
      JSONObject s = recent.optJSONObject(i);
      if (!s.optBoolean("hidden") && Core.id(s).startsWith("ytm:")) seed = s.optString("url");
    }
    LinearLayout box = col();
    block(parent, box);
    gap(parent, 17);
    if (seed.equals(recSeed) && recRows != null) {
      showRecommendations(box, recRows);
      return;
    }
    block(box, text("Memuat rekomendasi…", 14, SOFT, 5));
    String from = seed;
    String profile = Core.profile();
    MediaFiles.NETWORK.execute(
        () -> {
          org.json.JSONArray found = null;
          try {
            if (!from.isEmpty()) found = YouTube.mix(from);
          } catch (Throwable ignored) {
          }
          try {
            if (found == null || found.length() == 0)
              found = YouTube.songs("lagu populer Indonesia");
          } catch (Throwable ignored) {
          }
          org.json.JSONArray rows = found;
          main.post(
              () -> {
                if (isDestroyed() || !profile.equals(Core.profile()) || !box.isAttachedToWindow()) return;
                box.removeAllViews();
                if (rows == null) {
                  block(box, text("Rekomendasi gagal dimuat.", 14, SOFT, 5));
                  return;
                }
                recSeed = from;
                recRows = rows;
                showRecommendations(box, rows);
              });
        });
  }

  void showRecommendations(LinearLayout box, JSONArray found) {
    JSONArray rows = Core.run("recommendations","items",found).optJSONArray("items");
    if (rows == null || rows.length()==0) return;
    block(box, text("Rekomendasi YouTube Music", 19, WHITE, 8));
    gap(box, 8);
    for (int i = 0; i < Math.min(rows.length(), 12); i++) {
      JSONObject t = rows.optJSONObject(i);
      LinearLayout line = row();
      block(box, line);
      pad(line, 0, 7);
      ImageView art = new ImageView(this);
      art.setScaleType(ImageView.ScaleType.CENTER_CROP);
      add(line, art, 52, 52);
      YouTube.THUMBS.execute(
          () -> {
            android.graphics.Bitmap b = YouTube.thumb(t.optString("cover"));
            main.post(() -> art.setImageBitmap(b));
          });
      gap(line, 12);
      LinearLayout col = flex(line, col());
      block(col, one(t.optString("title"), 15, WHITE, 8));
      gap(col, 3);
      block(col, one(t.optString("artist"), 12, SOFT, 5));
      add(line,button(R.drawable.v_ellipsis,"Opsi lagu",SOFT,20,42,()->{
        Core.run("online","items",new JSONArray().put(t));
        JSONObject track = Core.run("get","id",Core.id(t)).optJSONObject("track");
        if (track != null) songMenu(track,"online","");
      }),42,42);
      tap(
          line,
          () -> {
            if (service == null) return;
            JSONObject r = Core.change("online", "items", rows, "id", t.optString("id"));
            service.start(r.optJSONObject("play"));
            toast("Memuat lagu…");
          });
    }
  }

  void moods(LinearLayout parent) {
    LinearLayout h = block(parent, row());
    JSONArray moods = homeModel().optJSONArray("moods");
    flex(h, one("BlueMood", 19, WHITE, 8));
    add(h, icon(R.drawable.v_globe, SOFT, 14), 14, 14);
    gap(h, 5);
    add(h, one("HP + Online", 11.5f, SOFT, 6), WRAP, 33);
    gap(parent, 9);
    LinearLayout cards = rail(parent);
    int size = Math.min(160, Math.max(120, (int) (width() * .36f)));
    for (int i = 0; i < 4; i++) {
      int index = i;
      FrameLayout tile = add(cards, new FrameLayout(this), size, size);
      round(tile, 19);
      frame(tile, art("mood" + i + ".webp", 0), FULL, FULL, Gravity.CENTER);
      View shade = new View(this);
      shade.setBackground(
          new GradientDrawable(
              GradientDrawable.Orientation.TOP_BOTTOM,
              new int[] {0x00000000, 0x07070e1b, 0xc7060f21}));
      frame(tile, shade, FULL, FULL, Gravity.CENTER);
      LinearLayout caption = frame(tile, row(), FULL, WRAP, Gravity.BOTTOM);
      pad(caption, 12, 11);
      flex(caption, one(moods.optJSONArray(i).optString(0), 16, WHITE, 8));
      add(caption, icon(R.drawable.v_chevron_right, WHITE, 17), 17, 17);
      tap(
          tile,
          () -> {
            mood(index,moods.optJSONArray(index));
          });
      if (i < 3) gap(cards, 12);
    }
    gap(parent, 14);
  }

  void mini() {
    LinearLayout glass = block(bottom, col());
    glass.setBackground(saver || !canAnimate() ? glass(22, alpha(glow, 235))
        : new GlassLens(viewport, glass, glass(22, alpha(glow, 180)), dp(22)));
    glass.setElevation(dp(4));
    pad(glass, 10, 7);
    LinearLayout bar = block(glass, row());
    ImageView cover = add(bar, cover(song, 12), 43, 43);
    gap(bar, 10);
    LinearLayout cap = flex(bar, col());
    block(cap, one(song.optString("title"), 14, WHITE, 8));
    gap(cap, 3);
    miniSub = block(cap, one(song.optString("artist"), 12, SOFT, 5));
    gap(bar, 5);
    if (width() >= 340)
      add(bar, button(R.drawable.v_skip_back,"Sebelumnya",WHITE,19,40,()->skip("prev")),40,40);
    playKey = button(R.drawable.v_play, "Putar", INK, 20, 40, this::toggle);
    playKey.setBackground(shape(accent, 24, 0));
    setPlayIcon(playKey);
    add(bar, playKey, 40, 40);
    add(
        bar,
        button(R.drawable.v_skip_forward, "Berikutnya", WHITE, 20, 42, () -> skip("next")),
        42,
        42);
    gap(glass, 4);
    miniProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    miniProgress.setMax(1000);
    miniProgress.setProgressTintList(ColorStateList.valueOf(accent));
    add(glass, miniProgress, FULL, 3);
    tap(glass, () -> go("player"));
    swipeMini(glass);
    cover.setContentDescription("Buka antrean");
    tap(cover, () -> go("queue"));
    if (newCover) enter(glass, 0, 9, .985f, 210);
    gap(bottom, 7);
  }

  void play(String src, String name, String q, String id, boolean random) {
    if (service == null) {
      toast("Pemutar sedang disiapkan.");
      return;
    }
    JSONObject result =
        Core.change("play", "src", src, "name", name, "q", q, "id", id, "random", random);
    JSONObject video = result.optJSONObject("video");
    if (video != null) {
      legacyLink(video);
      return;
    }
    if (result.has("error")) {
      toast(result.optString("error"));
      return;
    }
    service.start(result.optJSONObject("play"));
    if (!page("player")) go("player");
    else if (!currentId.equals(Core.id(service.song))) draw(false);
  }

  private int coverDirection = 1;

  void swipeTrack(boolean forward) {
    coverDirection = forward ? 1 : -1;
    if (service != null) service.skip(forward ? "next" : "prev");
  }

  void skip(String op) {
    coverDirection = "prev".equals(op) ? -1 : 1;
    if (service == null) return;
    if ("prev".equals(op) && service.song != null) service.previous();
    else service.skip(op);
  }

  void toggle() {
    if (service != null) service.toggle();
  }

  void requestMusic() {
    if (scanning) return;
    if (MediaFiles.allowed(this)) scan(true);
    else requestPermissions(new String[] {MediaFiles.AUDIO_PERMISSION}, PERMISSION);
  }

  public void onRequestPermissionsResult(int request, String[] perms, int[] results) {
    super.onRequestPermissionsResult(request, perms, results);
    if (request == PERMISSION) {
      if (MediaFiles.allowed(this)) scan(true);
      else {
        LinearLayout l = sheet("Akses musik belum aktif");
        block(
            l,
            text(
                "Kamu tetap bisa memilih lagu tertentu. Untuk memindai semua lagu, izinkan akses"
                    + " musik di pengaturan HP.",
                14,
                SOFT,
                5));
        option(l, R.drawable.v_file_music, "Pilih file", "", this::pickAudio);
        option(
            l,
            R.drawable.v_settings,
            "Info aplikasi",
            "",
            () ->
                startActivity(
                    new Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()))));
      }
    }
  }

  void scan(boolean report) {
    if (scanning) return;
    scanning = true;
    if (report) draw(true);
    MediaFiles.DISK.execute(
        () -> {
          JSONArray data = MediaFiles.scan(getApplicationContext());
          if (isDestroyed()) return;
          Core.run("scan", "items", data);
          main.post(
              () -> {
                if (isDestroyed()) return;
                scanning = false;
                tryResume();
                JSONObject s = Core.state();
                if (service != null
                    && service.song != null
                    && !Core.id(service.song).equals(Core.id(s.optJSONObject("track"))))
                  service.stopPlayer();
                if (service != null && service.song == null)
                  Core.loadLyrics(Core.id(s.optJSONObject("track")));
                if (report) {
                  toast(
                      s.optInt("count") == 0
                          ? "Belum ada lagu terdeteksi. Coba pilih file."
                          : s.optInt("count") + " lagu tersedia");
                }
                if (page("search")) {
                  if (!currentId.equals(Core.id(Core.state().optJSONObject("track")))) draw(true);
                  else results();
                } else draw(true);
              });
        });
  }

  void pickAudio() {
    pick(PICK, "audio/*");
  }

  void pick(int code, String mime) {
    Intent i =
        new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(mime)
            .addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
    if (code == PICK)
      i.setType("*/*")
          .putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"audio/*", "video/mp4"})
          .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
    try {
      startActivityForResult(i, code);
    } catch (Exception e) {
      toast("Pemilih file tidak tersedia.");
    }
  }

  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (request == YtAccount.LOGIN) {
      if (result == RESULT_OK) draw(true);
      return;
    }
    if (result != RESULT_OK || data == null) return;
    if (data.getData() != null) {
      if (request == PICK_MOTION) {
        if (motionId == null) return;
        Uri uri = data.getData();
        try {
          if (!"content".equals(uri.getScheme())) throw new SecurityException();
          getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
          saveMotion(motionId, uri.toString());
        } catch (SecurityException e) { toast("Pilih video dari penyimpanan HP."); }
        motionId = null;
        return;
      }
      if (request == QR) {
        scanImage(data.getData());
        return;
      }
      if (request == IMPORT) {
        readList(data.getData(), null);
        return;
      }
      if (request == POSTER || request == EXPORT) {
        saveResult(request, data.getData());
        return;
      }
      if (request == PHOTO) {
        renderPoster(posterSong, data.getData(), true);
        return;
      }
    }
    if (request == PICK) {
      List<Uri> uris = new ArrayList<>();
      if (data.getClipData() != null)
        for (int i = 0; i < data.getClipData().getItemCount(); i++)
          uris.add(data.getClipData().getItemAt(i).getUri());
      else if (data.getData() != null) uris.add(data.getData());
      boolean failed = false;
      for (Uri uri : uris)
        try {
          getContentResolver()
              .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception e) {
          failed = true;
        }
      if (failed) toast("Sebagian file tidak memberi akses tetap. Coba pemindaian.");
      if (!page("search")) tab("library");
      scan(true);
    } else if (request == LRC && data.getData() != null) {
      String id = lyricId;
      MediaFiles.DISK.execute(
          () -> {
            try {
              String raw =
                  new String(
                      MediaFiles.read(getContentResolver().openInputStream(data.getData()), 180000),
                      StandardCharsets.UTF_8);
              main.post(() -> applyLyrics(id, raw));
            } catch (Exception ex) {
              main.post(() -> toast("Pilih file LRC atau TXT UTF-8 hingga 180 KB."));
            }
          });
    }
  }

  void search() {
    LinearLayout heading = header("Cari", false);
    add(
        heading,
        button(R.drawable.v_audio_lines, "Kenali lagu", accent, 24, 44, this::recognition),
        44,
        44);
    add(heading, button(R.drawable.v_link, "Tambah tautan", WHITE, 21, 44, this::addLink), 44, 44);
    LinearLayout group = block(body, row());
    searchBox = input(online ? "Musik, genre, atau tautan" : "Judul, artis, atau album", query);
    add(group, searchBox, 0, 50, 1);
    gap(group, 9);
    ImageView submit = button(R.drawable.v_search, "Mulai pencarian", INK, 23, 48, () -> submit());
    submit.setBackground(shape(accent, 18, 0));
    add(group, submit, 48, 48);
    searchBox.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
    searchBox.setOnEditorActionListener(
        (v, k, e) -> {
          if (k == EditorInfo.IME_ACTION_SEARCH
              || (e != null
                  && e.getKeyCode() == KeyEvent.KEYCODE_ENTER
                  && e.getAction() == KeyEvent.ACTION_UP)) {
            submit();
            return true;
          }
          return false;
        });
    searchBox.addTextChangedListener(
        new TextWatcher() {
          public void onTextChanged(CharSequence s, int a, int b, int c) {
            query = s.toString();
            main.removeCallbacks(delayedSearch);
            main.postDelayed(delayedSearch, online ? 350 : 130);
          }

          public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

          public void afterTextChanged(Editable s) {}
        });
    gap(body, 13);
    LinearLayout tabs = block(body, row());
    add(
        tabs,
        pill(
            R.drawable.v_smartphone,
            "Di HP",
            !online,
            () -> {
              online = false;
              draw(false);
            }),
        WRAP,
        41);
    gap(tabs, 8);
    add(
        tabs,
        pill(
            R.drawable.v_globe,
            "Online",
            online,
            () -> {
              online = true;
              draw(false);
            }),
        WRAP,
        41);
    gap(body, 17);
    searchList = block(body, col());
    results();
  }

  void submit() {
    hideKeys();
    String q = query.trim();
    if (q.isEmpty()) {
      toast("Ketik judul atau nama artis.");
      return;
    }
    if (q.startsWith("https://")) {
      if (PlaylistIO.metadata(q) != null) {
        importDialog(q);
        return;
      }
      if (!Streams.valid(q)) {
        toast("Gunakan tautan file audio atau playlist publik yang didukung.");
        return;
      }
      streamDialog(q);
      return;
    }
    if (online && (q.contains("://") || q.contains("@"))) {
      toast("Masukkan judul atau nama artis.");
      return;
    }
    Core.change("history", "name", q);
    main.removeCallbacks(delayedSearch);
    if (online) submitted = q;
    catalog = false;
    results();
  }

  final JSONArray[] hits = new JSONArray[3];
  int pendingCatalogs, unavailable;
  volatile int activeQuery;
  boolean expanded;

  String correction = "";
  boolean checkingSpell;
  int musicResponses;
  final JSONArray[] extra = new JSONArray[2];
  final LinkedHashSet<String> knownTitles = new LinkedHashSet<>();

  void improve(int token, String term) {
    if (term.length() < 4 || term.length() > 90 || !query.trim().equals(remoteQ)) return;
    JSONArray options = new JSONArray();
    for (int i = 1; i <= 2; i++) {
      JSONArray rows = hits[i];
      if (rows == null) continue;
      for (int k = 0; k < rows.length(); k++) {
        JSONObject entry = rows.optJSONObject(k);
        if (entry.optInt("rank", 1000) <= 3) return;
        options.put(entry.optString("title"));
      }
    }
    for (String label : knownTitles) options.put(label);
    checkingSpell = true;
    MediaFiles.NETWORK.execute(
        () -> {
          if (activeQuery != token) return;
          String guess = Core.run("suggest", "q", term, "items", options).optString("q");
          if (guess.isEmpty())
            try {
              String data =
                  MediaFiles.text(
                      "https://suggestqueries.google.com/complete/search?client=firefox&hl=id&gl=id&q="
                          + Uri.encode(term),
                      160000);
              JSONArray choices = new JSONArray(data).getJSONArray(1);
              guess = Core.run("suggest", "q", term, "items", choices).optString("q");
            } catch (Exception ignored) {
            }
          if (guess.isEmpty()
              && term.length() >= 6
              && term.matches("[a-zA-Z]+")
              && activeQuery == token)
            try {
              JSONArray shorter = MediaFiles.titles(term.substring(0, term.length() * 2 / 3), 1);
              guess = Core.run("suggest", "q", term, "items", shorter).optString("q");
            } catch (Exception ignored) {
            }
          String fixed = guess;
          main.post(
              () -> {
                if (isDestroyed() || token != netToken) return;
                checkingSpell = false;
                correction = fixed;
                if (!fixed.isEmpty() && !fixed.contains("://")) {
                  for (int k = 0; k < 2; k++) {
                    int slot = k;
                    pendingCatalogs++;
                    MediaFiles.NETWORK.execute(
                        () -> {
                          if (activeQuery != token) return;
                          JSONArray data = null;
                          try {
                            data = MediaFiles.titles(fixed, slot + 1);
                          } catch (Exception ignored) {
                          }
                          JSONArray more = data;
                          main.post(
                              () -> {
                                if (token != netToken || isDestroyed()) return;
                                extra[slot] = more;
                                pendingCatalogs--;
                                if (online && catalog && query.trim().equals(remoteQ)) results();
                              });
                        });
                  }
                }
                if (online && catalog && query.trim().equals(remoteQ)) results();
              });
        });
  }

  void onlineSearch(String q) {
    String term = q.trim().replaceAll("\\s+", " ");
    if (term.isEmpty() || term.contains("://") || term.contains("@")) {
      toast("Masukkan judul atau nama artis.");
      return;
    }
    remoteQ = q.trim();
    int token = ++netToken;
    activeQuery = token;
    Arrays.fill(hits, null);
    Arrays.fill(extra, null);
    musicResponses = 0;
    checkingSpell = false;
    correction = "";
    pendingCatalogs = 3;
    unavailable = 0;
    expanded = false;
    results();
    for (int i = 0; i < 3; i++) {
      int index = i;
      MediaFiles.NETWORK.execute(
          () -> {
            if (token != activeQuery) return;
            JSONArray found = null;
            try {
              found = index == 0 ? MediaFiles.online(term) : MediaFiles.titles(term, index);
            } catch (Exception ignored) {
            }
            JSONArray rows = found;
            main.post(
                () -> {
                  if (token != netToken || isDestroyed()) return;
                  pendingCatalogs--;
                  if (rows == null) unavailable++;
                  hits[index] = rows;
                  if (index > 0) {
                    if (rows != null)
                      for (int j = 0; j < rows.length(); j++) {
                        knownTitles.add(rows.optJSONObject(j).optString("title"));
                        if (knownTitles.size() > 80)
                          knownTitles.remove(knownTitles.iterator().next());
                      }
                    if (++musicResponses == 2) improve(token, term);
                  }
                  if (index == 0 && rows != null) Core.run("net", "items", rows);
                  if (online && catalog && query.trim().equals(remoteQ)) results();
                });
          });
    }
  }

  void catalogResults(LinearLayout l, String q) {
    JSONObject local = Core.run("browse", "src", "device", "q", q, "limit", 4);
    boolean own = local.optInt("total") > 0;
    if (own) {
      section(
          l,
          "Koleksimu",
          "Semua",
          () -> {
            online = false;
            draw(false);
          });
      drawSongs(l, local.optJSONArray("items"), "device", "", q, 0);
      gap(l, 12);
    }
    if (!q.equals(remoteQ)) {
      rowEntry(l, R.drawable.v_search, "Cari online", q, this::submit);
      return;
    }
    if (checkingSpell) {
      block(l, text("Mencari ejaan yang mirip…", 13, SOFT, 6));
      gap(l, 8);
    }
    if (!correction.isEmpty()) {
      String fix = correction;
      rowEntry(
          l,
          R.drawable.v_search,
          "Mungkin maksudmu “" + fix + "”",
          "Ketuk untuk mencari dengan ejaan ini",
          () -> searchOnline(fix));
    }
    LinkedHashMap<String, JSONObject> songs = new LinkedHashMap<>();
    ArrayList<JSONObject> ranked = new ArrayList<>();
    for (JSONArray group : new JSONArray[] {hits[1], hits[2], extra[0], extra[1]}) {
      if (group == null) continue;
      for (int k = 0; k < group.length(); k++) {
        JSONObject t = group.optJSONObject(k);
        if (t != null) ranked.add(t);
      }
    }
    ranked.sort(Comparator.comparingInt(t -> t.optInt("rank", 1000)));
    for (JSONObject t : ranked) songs.putIfAbsent(t.optString("key"), t);
    boolean audio = hits[0] != null && hits[0].length() > 0;
    if (pendingCatalogs > 0) {
      if (songs.isEmpty() && !audio) add(l,new ListeningViews.Skeleton(this),FULL,264);
      block(l, text("Mencari di " + pendingCatalogs + " sumber…", 12, SOFT, 6));
      gap(l, 6);
    }
    if (!songs.isEmpty()) {
      section(
          l,
          "Judul dan artis",
          songs.size() > 4 ? (expanded ? "Ringkas" : "Semua") : null,
          songs.size() > 4
              ? () -> {
                expanded = !expanded;
                results();
              }
              : null);
      int shown = 0;
      for (JSONObject t : songs.values()) {
        if (!expanded && shown++ >= 4) break;
        LinearLayout line = add(l, row(), FULL, 68);
        ImageView glyph = icon(R.drawable.v_music, accent, 22);
        glyph.setBackground(shape(glow, 13, 0));
        pad(glyph, 11, 11);
        add(line, glyph, 45, 45);
        gap(line, 12);
        LinearLayout col = flex(line, col());
        block(col, one(t.optString("title"), 15, WHITE, 8));
        gap(col, 3);
        block(col, one(t.optString("artist") + "  ·  " + t.optString("source"), 12, SOFT, 5));
        add(
            line,
            button(
                R.drawable.v_external_link,
                "Pilihan lagu",
                accent,
                18,
                42,
                () -> titleOptions(t)),
            42,
            42);
        tap(line, () -> titleOptions(t));
      }
      gap(l, 10);
    }
    if (audio) {
      section(l, "Putar di Bluesic", null, null);
      block(l, one("Openverse  ·  CC0 / domain publik", 12, SOFT, 6));
      showList(l, "net", "", "", 0);
    }
    if (!own && !audio && pendingCatalogs == 0 && !checkingSpell) {
      if (songs.isEmpty())
        block(
            l,
            text(
                unavailable >= 2
                    ? "Katalog belum terhubung. Periksa jaringan atau cari di layanan musik."
                    : "Belum ada hasil yang cocok. Coba tambahkan nama artis.",
                14,
                SOFT,
                6));
      else
        block(
            l,
            text(
                "Untuk memutar di latar belakang dengan Bluesic, pilih file lagu yang kamu punya.",
                13,
                SOFT,
                5));
      rowEntry(
          l, R.drawable.v_file_music, "Pilih audio atau MP4", "Putar dari HP", this::pickAudio);
      if (!MediaFiles.allowed(this))
        rowEntry(l, R.drawable.v_folder_open, "Pindai koleksi HP", "", this::requestMusic);
    }
    if (pendingCatalogs == 0 && unavailable > 0)
      rowEntry(
          l,
          R.drawable.v_refresh_cw,
          "Coba lagi",
          unavailable + " sumber belum terhubung",
          () -> onlineSearch(q));
    rowEntry(
        l,
        R.drawable.v_external_link,
        "Putar dari YouTube",
        q,
        () -> playOnline(Core.obj("title", q, "artist", "")));
    rowEntry(
        l,
        R.drawable.v_external_link,
        "Cari di Spotify",
        q,
        () -> external("https://open.spotify.com/search/" + Uri.encode(q)));
  }

  String submitted = "";
  boolean catalog;
  int ytToken;
  String ytQuery = "", ytError = "";
  org.json.JSONArray ytRows;

  void ytResults(LinearLayout l, String q) {
    if (!q.equals(ytQuery)) {
      ytQuery = q;
      ytRows = null;
      ytError = "";
      MediaFiles.NETWORK.execute(
          () -> {
            org.json.JSONArray rows = null;
            String error = "";
            try {
              rows = YouTube.songs(q);
            } catch (Throwable e) {
              error = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
            org.json.JSONArray found = rows;
            String why = error;
            main.post(
                () -> {
                  if (!q.equals(ytQuery) || isDestroyed()) return;
                  ytRows = found;
                  ytError = why;
                  if (online && !catalog && query.trim().equals(q)) results();
                });
          });
    }
    if (ytRows == null) {
      if (ytError.isEmpty()) add(l,new ListeningViews.Skeleton(this),FULL,264);
      block(l, text(ytError.isEmpty() ? "Memuat lagu…" : "Gagal memuat. " + ytError, 14, SOFT, 5));
      if (!ytError.isEmpty()) rowEntry(l, R.drawable.v_refresh_cw, "Coba lagi", "", () -> {
        ytQuery = "";
        results();
      });
      return;
    }
    org.json.JSONArray rows = ytRows;
    if (rows.length() == 0)
      block(l, text("Lagu tidak ditemukan. Coba tambahkan nama artis.", 14, SOFT, 5));
    for (int i = 0; i < rows.length(); i++) {
      int index = i;
      JSONObject t = rows.optJSONObject(i);
      LinearLayout line = block(l, row());
      pad(line, 0, 7);
      ImageView art = new ImageView(this);
      art.setScaleType(ImageView.ScaleType.CENTER_CROP);
      add(line, art, 52, 52);
      YouTube.THUMBS.execute(
          () -> {
            android.graphics.Bitmap b = YouTube.thumb(t.optString("cover"));
            main.post(() -> art.setImageBitmap(b));
          });
      gap(line, 12);
      LinearLayout col = flex(line, col());
      block(col, one(t.optString("title"), 15, WHITE, 8));
      gap(col, 3);
      block(col, one(t.optString("artist"), 12, SOFT, 5));
      tap(
          line,
          () -> {
            if (service == null) return;
            JSONObject r = Core.change("online", "items", rows, "id", t.optString("id"));
            service.start(r.optJSONObject("play"));
            toast("Memuat lagu…");
          });
      line.setOnLongClickListener(
          v -> {
            Core.run("online", "items", rows);
            songMenu(
                Core.run("get", "id", t.optString("id")).optJSONObject("track"), "online", "");
            return true;
          });
    }
  }

  void playOnline(JSONObject t) {
    int token = ++ytToken;
    String title = t.optString("title"), artist = t.optString("artist");
    toast("Mencari lagu…");
    MediaFiles.NETWORK.execute(
        () -> {
          JSONObject song = null;
          String error = "";
          try {
            song = YouTube.find(title, artist);
          } catch (Throwable e) {
            error = e.getClass().getSimpleName() + ": " + e.getMessage();
          }
          JSONObject found = song;
          String why = error;
          main.post(
              () -> {
                if (token != ytToken || isDestroyed()) return;
                if (found == null || service == null) {
                  toast("Gagal memutar. " + why);
                  return;
                }
                service.start(found);
                if (!page("player")) go("player");
                else draw(false);
              });
        });
  }

  void titleOptions(JSONObject t) {
    LinearLayout l = sheet(t.optString("title"));
    block(l, text(t.optString("artist"), 15, SOFT, 7));
    String key = t.optString("title").split("[(]", 2)[0].trim();
    if (!key.isEmpty()) {
      JSONArray rows =
          Core.run("browse", "src", "device", "q", key, "limit", 4).optJSONArray("items");
      if (rows.length() > 0) {
        section(l, "Putar dari koleksi", null, null);
        drawSongs(l, rows, "device", "", key, 0);
      }
    }
    option(
        l,
        R.drawable.v_external_link,
        "Buka di " + t.optString("source"),
        "Layanan musik resmi",
        () -> external(t.optString("url")));
    option(
        l,
        R.drawable.v_file_music,
        "Pilih audio atau MP4",
        "Putar di Bluesic dari file milikmu",
        this::pickAudio);
  }

  void results() {
    if (!page("search") || searchList == null) return;
    LinearLayout l = searchList;
    l.removeAllViews();
    String q = query.trim();
    if (q.isEmpty()) {
      if (online) {
        moods(l);
        section(l, "Jelajahi genre", null, null);
        JSONArray tags = homeModel().optJSONArray("genre");
        for (int j = 0; j < tags.length(); j += 2) {
          LinearLayout pair = block(l, row());
          for (int k = j; k < j + 2; k++) {
            String tag = tags.optString(k);
            if (k != j) gap(pair, 9);
            LinearLayout t = add(pair, row(), 0, 54, 1);
            pad(t, 13, 0);
            int[] bgc = {
              0xff24567e,
              0xff624876,
              0xff37585c,
              0xff7b4258,
              0xff305749,
              0xff494684,
              0xff84462d,
              0xff24526c
            };
            t.setBackground(gradient(bgc[k % bgc.length], panel, 15));
            flex(t, one(tag, 14, WHITE, 8));
            add(t, icon(R.drawable.v_play, WHITE, 16), 16, 16);
            tap(t, () -> searchOnline(tag));
          }
          gap(l, 9);
        }
        rowEntry(
            l,
            R.drawable.v_link,
            "Tautan audio",
            "File MP3, FLAC, AAC, OGG atau M4A",
            () -> streamDialog(""));
        block(
            l,
            text(
                "Tekan Cari untuk mencari di YouTube Music. Ketuk lagu untuk memutar atau tahan untuk membuka menu.",
                12,
                SOFT,
                5));
      } else {
        rowEntry(
            l,
            R.drawable.v_folder_open,
            "Pindai lagu di HP",
            "Baca judul, artis, dan album",
            this::requestMusic);
        rowEntry(l, R.drawable.v_file_music, "Pilih file audio", "", this::pickAudio);
      }
      gap(l, 14);
      JSONArray h = Core.state().optJSONArray("history");
      if (h.length() > 0) {
        section(
            l,
            "Pencarian terakhir",
            "Hapus",
            () -> {
              Core.change("clearHistory");
              results();
            });
        for (int i = 0; i < h.length(); i++) {
          String word = h.optString(i);
          LinearLayout item = block(l,row());
          add(item,icon(R.drawable.v_history,SOFT,20),24,24);
          gap(item,12);
          flex(item,one(word,15,WHITE,7));
          tap(item,()->{
            searchBox.setText(word);
            searchBox.setSelection(word.length());
            submit();
          });
          add(item,button(R.drawable.v_x,"Hapus pencarian "+word,SOFT,16,46,()->{
            Core.change("forgetQuery","name",word);
            results();
          }),46,46);
        }
      }
      return;
    }
    if (online) {
      if (!q.equals(submitted)) {
        rowEntry(l, R.drawable.v_search, "Cari atau buka tautan",
            "Tekan Cari untuk melanjutkan", this::submit);
      } else if (catalog && q.equals(remoteQ)) {
        rowEntry(l, R.drawable.v_arrow_left, "Kembali ke YouTube Music", "", this::submit);
        catalogResults(l, q);
      } else {
        rowEntry(l, R.drawable.v_globe, "Cari di sumber lain",
            "Apple Music, Deezer, Openverse dan saran ejaan Google",
            () -> { catalog = true; onlineSearch(q); });
        section(l, "YouTube Music", null, null);
        ytResults(l, q);
      }
    } else {
      showList(l, "device", "", q, 0);
      rowEntry(l, R.drawable.v_globe, "Cari audio online", q, () -> searchOnline(q));
    }
  }

  void library() {
    LinearLayout h = header("Koleksi", !back.isEmpty());
    add(
        h,
        button(R.drawable.v_refresh_cw, "Pindai lagu", accent, 21, 44, this::requestMusic),
        44,
        44);
    add(
        h,
        button(
            R.drawable.v_plus,
            "Tambahkan",
            WHITE,
            23,
            44,
            () -> {
              LinearLayout l = sheet("Tambahkan");
              option(l, R.drawable.v_folder_open, "Pindai semua lagu", "", this::requestMusic);
              option(l, R.drawable.v_file_music, "Pilih file audio", "", this::pickAudio);
              option(l, R.drawable.v_list_plus, "Playlist baru", "", () -> editName("", ""));
              option(
                  l,
                  R.drawable.v_import,
                  "Impor playlist",
                  "Tautan atau file",
                  () -> importDialog(""));
              option(l, R.drawable.v_link, "Tautan audio HTTPS", "", () -> streamDialog(""));
              option(
                  l,
                  R.drawable.v_users,
                  "Gabung dengar bareng",
                  "Masukkan kode dari teman",
                  this::join);
            }),
        44,
        44);
    String[] ids = {"all", "fav", "playlists", "downloads", "streams", "artist", "album"},
        labels = {"Di HP", "Favorit", "Playlist", "Unduhan", "Tautan", "Artis", "Album"};
    LinearLayout cards = rail(body);
    int selected = 0;
    for (int i = 0; i < ids.length; i++) {
      String choice = ids[i];
      if (choice.equals(route.src)) selected = i;
      add(
          cards,
          pill(
              0,
              labels[i],
              choice.equals(route.src),
              () -> {
                route.src = choice;
                route.offset = 0;
                route.scroll = 0;
                draw(false);
              }),
          WRAP,
          39);
      gap(cards, 8);
    }
    if (selected >= 2) {
      int dest = selected * 2;
      cards.post(
          () ->
              ((HorizontalScrollView) cards.getParent())
                  .scrollTo(Math.max(0, cards.getChildAt(dest).getLeft() - dp(20)), 0));
    }
    gap(body, 19);
    switch (route.src) {
      case "downloads":
        rowEntry(
            body,
            R.drawable.v_download,
            "Disimpan di HP",
            Streams.pending(this).getAll().size() + " unduhan sedang diproses",
            this::refreshDownloads);
        showList(body, route.src, "", "", route.offset);
        break;
      case "streams":
        rowEntry(
            body,
            R.drawable.v_link,
            "Tambah tautan audio",
            "File langsung lewat HTTPS",
            () -> streamDialog(""));
        showList(body, route.src, "", "", route.offset);
        break;
      case "playlists":
        {
          rowEntry(body, R.drawable.v_list_plus, "Buat playlist", "", () -> editName("", ""));
          rowEntry(
              body,
              R.drawable.v_import,
              "Impor playlist",
              "Spotify, Apple Music, CSV, M3U, TXT, JSON",
              () -> importDialog(""));
          rowEntry(
              body,
              R.drawable.v_qr_code,
              "Pindah playlist lewat QR",
              "HP atau komputer",
              this::qrMenu);
          JSONArray lists = state.optJSONArray("lists");
          for (int i = 0; i < lists.length(); i++) {
            JSONObject list = lists.optJSONObject(i);
            String title = list.optString("name");
            rowEntry(
                body,
                R.drawable.v_list_music,
                title,
                list.optInt("size") + " lagu" + (list.isNull("playlistId") ? "" : " · YouTube Music"),
                () -> go("browse", "list", title));
          }
          break;
        }
      case "album":
      case "artist":
        {
          String type = route.src;
          JSONObject result = Core.run("groups", "name", type, "offset", route.offset);
          JSONArray groups = result.optJSONArray("items");
          for (int i = 0; i < groups.length(); i++) {
            JSONObject g = groups.optJSONObject(i);
            String title = g.optString("name");
            rowEntry(
                body,
                type.equals("album") ? R.drawable.v_disc_3 : R.drawable.v_user_round,
                title,
                g.optInt("size") + " lagu",
                () -> go("browse", type, title));
          }
          if (groups.length() == 0)
            block(
                body,
                text(
                    "Belum ada data. Pindai musik yang memiliki informasi artis dan album.",
                    14,
                    SOFT,
                    5));
          pages(body, result.optInt("total"), 60);
          break;
        }
      default:
        showList(body, route.src, "", "", route.offset);
    }
  }

  void browse() {
    LinearLayout h = header(route.name, true);
    if (route.src.equals("list"))
      add(
          h,
          button(
              R.drawable.v_ellipsis,
              "Kelola playlist",
              WHITE,
              23,
              44,
              () -> {
                String name = route.name;
                LinearLayout l = sheet(name);
                option(
                    l,
                    R.drawable.v_save,
                    "Ekspor daftar lagu",
                    "Simpan CSV judul dan artis",
                    () -> exportList("list", name));
                option(
                    l,
                    R.drawable.v_qr_code,
                    "Kirim dengan QR",
                    "Judul dan artis",
                    () -> sendQr("list", name));
                option(l, R.drawable.v_pencil, "Ubah nama", "", () -> editName(name, ""));
                option(
                    l,
                    R.drawable.v_list_plus,
                    "Tambah dari koleksi",
                    "Ketuk menu lagu untuk memilih playlist",
                    () -> tab("library"));
                option(
                    l,
                    R.drawable.v_trash_2,
                    "Hapus playlist",
                    "File lagu tetap di HP",
                    () -> {
                      LinearLayout check = sheet("Hapus playlist ini?");
                      block(check, text(name, 15, SOFT, 7));
                      option(
                          check,
                          R.drawable.v_trash_2,
                          "Ya, hapus playlist",
                          "",
                          () -> {
                            Core.change("delete", "name", name);
                            onBackPressed();
                          });
                    });
              }),
          44,
          44);
    showList(
        body,
        route.src,
        route.src.equals("list") || route.src.equals("album") || route.src.equals("artist")
            ? route.name
            : "",
        "",
        route.offset);
  }

  void showList(LinearLayout l, String src, String name, String q, int offset) {
    int limit = 48;
    JSONObject result =
        Core.run("browse", "src", src, "name", name, "q", q, "limit", limit, "offset", offset);
    int n = result.optInt("total");
    if (n == 0) {
      String message;
      switch (src) {
        case "streams":
          message = "Tambahkan alamat audio milikmu untuk memutarnya di sini.";
          break;
        case "downloads":
          message = "Ketuk menu lagu online, lalu pilih Simpan offline.";
          break;
        case "fav":
          message = "Ketuk hati di pemutar atau menu lagu untuk menyimpannya di sini.";
          break;
        case "list":
          message = "Buka menu lagu di koleksi, lalu pilih Tambah ke playlist.";
          break;
        case "recent":
          message = "Lagu yang kamu putar akan muncul di sini.";
          break;
        default:
          message =
              !q.isEmpty()
                  ? "Tidak ada yang cocok di HP."
                  : scanning ? "Sedang memindai…" : "Koleksi lokal masih kosong.";
      }
      gap(l, 8);
      block(l, text(message, 14, SOFT, 5));
      gap(l, 15);
      if (src.equals("all") || src.equals("device")) {
        add(l, pill(R.drawable.v_folder_open, "Pindai lagu", true, this::requestMusic), WRAP, 44);
        rowEntry(l, R.drawable.v_file_music, "Pilih file sendiri", "", this::pickAudio);
      } else
        add(
            l,
            pill(R.drawable.v_library_big, "Lihat semua lagu", true, () -> tab("library")),
            WRAP,
            43);
      return;
    }
    LinearLayout line = block(l, row());
    flex(line, one(n + " lagu", 13, SOFT, 7));
    {
      add(
          line,
          button(R.drawable.v_shuffle, "Acak", accent, 21, 43, () -> play(src, name, q, "", true)),
          43,
          43);
      add(
          line,
          button(
              R.drawable.v_circle_play,
              "Putar semua",
              accent,
              28,
              44,
              () -> play(src, name, q, "", false)),
          44,
          44);
    }
    gap(l, 6);
    drawSongs(l, result.optJSONArray("items"), src, name, q, offset);
    if (page("search") && n > limit)
      block(
          l,
          text(
              "Menampilkan 48 teratas. Perjelas kata pencarian untuk menyaring hasil.",
              13,
              SOFT,
              5));
    else pages(l, n, limit);
  }

  void pages(LinearLayout l, int total, int size) {
    if (total <= size) return;
    gap(l, 10);
    LinearLayout nav = block(l, row());
    if (route.offset > 0)
      add(
          nav,
          button(
              R.drawable.v_chevron_left,
              "Sebelumnya",
              accent,
              22,
              45,
              () -> {
                route.offset = Math.max(0, route.offset - size);
                route.scroll = 0;
                draw(false);
              }),
          45,
          45);
    flex(
        nav,
        center(
            text(
                (route.offset + 1)
                    + " – "
                    + Math.min(route.offset + size, total)
                    + " dari "
                    + total,
                13,
                SOFT,
                6)));
    if (route.offset + size < total)
      add(
          nav,
          button(
              R.drawable.v_chevron_right,
              "Berikutnya",
              accent,
              22,
              45,
              () -> {
                route.offset += size;
                route.scroll = 0;
                draw(false);
              }),
          45,
          45);
  }

  void drawSongs(LinearLayout l, JSONArray tracks, String src, String name, String q, int offset) {
    if (tracks == null) return;
    for (int i = 0; i < tracks.length(); i++) {
      JSONObject s = tracks.optJSONObject(i);
      if (s == null) continue;
      int index = offset + i;
      String id = Core.id(s);
      boolean now = id.equals(currentId);
      boolean queue = src.equals("queue");
      LinearLayout line = add(l, row(), FULL, 67);
      add(line, cover(s, 12), 50, 50);
      gap(line, 12);
      LinearLayout meta = flex(line, col());
      block(meta, one(s.optString("title"), 14.5f, now ? accent : WHITE, 8));
      gap(meta, 3);
      block(meta, one(Core.detail(s), 12, SOFT, 5));
      if (s.optBoolean("liked")) {
        gap(line, 7);
        add(line, icon(R.drawable.v_love, 0xffff90b6, 15), 15, 15);
      }
      if (queue && !now)
        add(
            line,
            button(
                R.drawable.v_x,
                "Keluarkan dari antrean",
                SOFT,
                19,
                44,
                () -> {
                  Core.change("removeQ", "value", index);
                  if (service != null) service.cancelNext();
                  draw(true);
                }),
            44,
            44);
      else
        add(
            line,
            button(
                R.drawable.v_ellipsis_vertical,
                "Menu lagu",
                SOFT,
                20,
                44,
                () -> songMenu(s, src, name)),
            44,
            44);
      line.setOnLongClickListener(
          v -> {
            if (queue) reorder(index);
            else songMenu(s, src, name);
            return true;
          });
      tap(
          line,
          () -> {
            if (queue && service != null) {
              service.start(Core.change("jump", "value", index).optJSONObject("play"));
              onBackPressed();
            } else play(src, name, q, id, false);
          });
    }
  }

  void keepYt(JSONObject s, boolean remove) {
    String id = Core.id(s);
    java.io.File file = Streams.file(this, id);
    if (file == null) {
      toast("Penyimpanan tidak tersedia.");
      return;
    }
    if (remove) {
      file.delete();
      Core.change("undownload", "id", id);
      draw(true);
      return;
    }
    toast("Mengunduh…");
    android.content.Context app = getApplicationContext();
    MediaFiles.NETWORK.execute(
        () -> {
          String message = "Tersimpan offline.";
          java.io.File part = new java.io.File(file.getPath() + ".part");
          try {
            YouTube.save(s, part);
            if (!part.renameTo(file)) throw new java.io.IOException("Gagal menyimpan berkas");
            Core.change("keepOnline", "id", id);
          } catch (Throwable e) {
            part.delete();
            message = "Unduhan gagal: " + e.getMessage();
          }
          String done = message;
          main.post(
              () -> {
                android.widget.Toast.makeText(app, done, 1).show();
                if (!isDestroyed()) draw(true);
              });
        });
  }

  /** Sampul besar yang bergerak pelan dengan baris lirik; layar tetap menyala. */
  void ambientMode() {
    if (service == null || service.song == null) return;
    android.app.Dialog dialog =
        new android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
    dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    LinearLayout page = col();
    page.setGravity(Gravity.CENTER);
    boolean compact = height() < 520;
    pad(page, 24, compact ? 4 : 16);
    FrameLayout stage = new FrameLayout(this);
    int diameter = Math.min(Math.min(width(), height()) / 2, Math.max(64, (height()-170)*2/3));
    add(page, stage, diameter, diameter);
    gap(page, diameter / 4 + 8);
    TextView title = text("", compact ? 15 : 19, WHITE, 8);
    TextView lyric = text("", compact ? 16 : 22, SOFT, 7);
    title.setMaxLines(1);
    lyric.setLines(compact ? 2 : 3);
    block(page, center(title));
    gap(page, compact ? 4 : 12);
    block(page, center(lyric));
    TextView timing = center(text("Atur waktu lirik", 13, accent, 7));
    pad(timing, 16, 12);
    tap(timing, this::adjustTiming);
    add(page, timing, WRAP, WRAP);
    ListeningViews.Space visual = new ListeningViews.Space(this, stage);
    Runnable tick =
        new Runnable() {
          String shown = "", lastText = "";
          int lastVisible = -1;
          long nextVisual;

          @Override
          public void run() {
            if (!dialog.isShowing()) return;
            if (service == null || service.song == null) { dialog.dismiss(); return; }
            if (!active) { main.postDelayed(this, 750); return; }
            String id = Core.id(service.song);
            if (!id.equals(shown)) {
              shown = id;
              stage.removeAllViews();
              frame(stage, cover(service.song, diameter/2), diameter, diameter, Gravity.CENTER);
              title.setText(service.song.optString("title"));
              nextVisual = 0;
            }
            long now = android.os.SystemClock.uptimeMillis();
            if (now >= nextVisual) {
              if (canAnimate() && !saver && service.playing && !service.buffering) {
                float scale = 1f + .04f * (1f - (float) Math.cos(now * .0006));
                stage.animate().scaleX(scale).scaleY(scale).setDuration(340).start();
              }
              visual.sync(service);
              nextVisual = now + 300;
            }
            JSONObject cue = service.currentLine();
            String line = cue.optString("text");
            int end = Math.min(line.length(), Math.max(0, cue.optInt("visible")));
            if (end != lastVisible || !line.equals(lastText)) {
              lastText = line;
              lastVisible = end;
              SpannableString mark = new SpannableString(end == 0 ? "" : line);
              if (end > 0) mark.setSpan(new android.text.style.ForegroundColorSpan(WHITE),
                  0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
              lyric.setText(mark);
            }
            main.postDelayed(this, service.lyricDelay(cue));
          }
        };
    page.setOnClickListener(v -> dialog.dismiss());
    dialog.setOnDismissListener(d -> main.removeCallbacks(tick));
    FrameLayout surface=new FrameLayout(this);
    frame(surface,visual,FULL,FULL,Gravity.CENTER);
    frame(surface,page,FULL,FULL,Gravity.CENTER);
    dialog.setContentView(surface);
    dialog.show();
    main.post(tick);
  }

  void toggleIsland() {
    if (Island.shown()) {
      Island.hide();
      return;
    }
    if (!android.provider.Settings.canDrawOverlays(this)) {
      toast("Izinkan Bluesic tampil di atas aplikasi lain, lalu coba lagi.");
      startActivity(
          new android.content.Intent(
              android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
              Uri.parse("package:" + getPackageName())));
      return;
    }
    if (service != null) Island.show(service);
  }

  void songMenu(JSONObject s, String src, String list) {
    String id = Core.id(s);
    boolean liked = s.optBoolean("liked");
    LinearLayout l = sheet(s.optString("title"));
    if (id.equals(currentId)) {
      option(l,R.drawable.v_sparkles,"BlueSpace","Visual layar penuh",this::ambientMode);
      option(l,R.drawable.v_palette,"Desain pemutar",DESIGNS[experience().getInt("design",0)],
          () -> selectPlayer("design","Desain pemutar",DESIGNS));
    }
    option(
        l,
        liked ? R.drawable.v_love : R.drawable.v_heart,
        liked ? "Lepas dari favorit" : "Simpan ke favorit",
        "",
        () -> {
          Core.change("like", "id", id);
          draw(true);
        });
    if (!Core.video(s)) {
      boolean hidden = s.optBoolean("hidden");
      option(l,hidden ? R.drawable.v_refresh_cw : R.drawable.v_minus,
          hidden ? "Tampilkan di rekomendasi" : "Tidak tertarik",
          "Koleksi dan antrean tetap sama", () -> {
            Core.change("visibility","id",id,"hidden",!hidden);
            draw(true);
            toast(hidden ? "Rekomendasi dipulihkan" : "Disembunyikan dari rekomendasi");
          });
    }
    option(l, R.drawable.v_list_plus, "Tambah ke playlist", "", () -> chooseList(id));
    option(l, R.drawable.v_play, "Sampul video", "Pilih video dari HP · tanpa suara",
        () -> {
          motionId = id;
          if (state.optBoolean("still") || saver) toast("Aktifkan animasi dan matikan mode hemat agar video tampil.");
          pick(PICK_MOTION, "video/*");
        });
    if (Core.settings("motion").contains(id))
      option(l, R.drawable.v_minus, "Lepas sampul video", "Kembali ke gambar", () -> saveMotion(id, null));

    if (service != null && id.equals(Core.id(service.song)))
      option(
          l,
          R.drawable.v_text_quote,
          Island.shown() ? "Matikan Dynamic Island" : "Dynamic Island",
          "Lirik mengambang di atas layar",
          this::toggleIsland);
    if (src.equals("list"))
      option(
          l,
          R.drawable.v_minus,
          "Keluarkan dari playlist",
          "",
          () -> {
            Core.change("remove", "name", list, "id", id);
            draw(true);
          });
    if (id.startsWith("ytm:")) {
      boolean offline = s.optBoolean("offline");
      option(
          l,
          offline ? R.drawable.v_trash_2 : R.drawable.v_download,
          offline ? "Hapus unduhan" : "Simpan offline",
          offline ? "Hanya hapus salinan di Bluesic" : "Pastikan kamu berhak menyimpan audio ini",
          () -> keepYt(s, offline));
    }
    if (!Core.video(s)) {
      if (Streams.web(id)) {
        option(
            l,
            s.optBoolean("offline") ? R.drawable.v_trash_2 : R.drawable.v_download,
            s.optBoolean("offline") ? "Hapus unduhan" : "Simpan offline",
            s.optBoolean("offline")
                ? "Hanya hapus salinan di Bluesic"
                : "Pastikan kamu berhak menyimpan audio ini",
            () -> offline(s));
        if (src.equals("streams"))
          option(
              l,
              R.drawable.v_minus,
              "Lepas dari tautan",
              "",
              () -> {
                Core.change("forgetStream", "id", id);
                draw(true);
              });
        if (s.optString("origin").startsWith("https://"))
          option(
              l,
              R.drawable.v_globe,
              "Sumber dan lisensi",
              s.optString("album"),
              () -> external(s.optString("origin")));
      }
      option(l, R.drawable.v_image, "Poster lagu", "", () -> posterOptions(s));
      if (id.equals(currentId))
        option(l, R.drawable.v_users, "Dengar bareng", "Ruang Wi-Fi atau kode posisi", () -> invite(s));
      if (id.startsWith("content://"))
        option(l, R.drawable.v_alarm_clock, "Alarm musik", "Gunakan aplikasi Jam", () -> alarm(s));
      option(l, R.drawable.v_skip_forward, "Putar setelah ini", "", () -> enqueue(id, true));
      option(l, R.drawable.v_list_ordered, "Tambah ke akhir antrean", "", () -> enqueue(id, false));
      String artist = s.optString("artist");
      String album = s.optString("album");
      if (!artist.isEmpty())
        option(
            l,
            R.drawable.v_user_round,
            "Lihat artis",
            artist,
            () -> go("browse", "artist", artist));
      if (!album.isEmpty())
        option(l, R.drawable.v_album, "Lihat album", album, () -> go("browse", "album", album));
    } else
      option(
          l,
          R.drawable.v_external_link,
          "Buka di YouTube",
          "",
          () -> external("https://www.youtube.com/watch?v=" + id.substring(3)));
    option(
        l,
        R.drawable.v_share_2,
        "Bagikan",
        "",
        () ->
            share(
                s.optString("title")
                    + " — "
                    + s.optString("artist")
                    + (Core.video(s) ? "\nhttps://youtu.be/" + id.substring(3) : "")));
  }

  void enqueue(String id, boolean soon) {
    JSONObject r = Core.change("enqueue", "id", id, "soon", soon);
    if (r.has("play") && service != null) service.start(r.optJSONObject("play"));
    else toast(r.optString("error", soon ? "Diputar setelah lagu ini" : "Masuk antrean"));
    if (service != null) service.cancelNext();
    draw(true);
  }

  void chooseList(String id) {
    LinearLayout l = sheet("Pilih playlist");
    option(l, R.drawable.v_plus, "Playlist baru", "", () -> editName("", id));
    JSONArray lists = Core.state().optJSONArray("lists");
    for (int i = 0; i < lists.length(); i++) {
      String name = lists.optJSONObject(i).optString("name");
      option(
          l,
          R.drawable.v_list_music,
          name,
          "",
          () -> {
            JSONObject r = Core.change("add", "name", name, "id", id);
            toast(r.optString("error", "Ditambahkan ke " + name));
            draw(true);
          });
    }
  }

  void editName(String old, String id) {
    LinearLayout l = sheet(old.isEmpty() ? "Playlist baru" : "Ubah nama");
    EditText ed = input("Nama playlist", old);
    add(l, ed, FULL, 52);
    gap(l, 15);
    Runnable save =
        () -> {
          String name = ed.getText().toString().trim();
          JSONObject r =
              Core.change(old.isEmpty() ? "create" : "rename", "name", name, "old", old, "id", id);
          if (r.has("error")) {
            ed.setError(r.optString("error"));
            return;
          }
          closeSheet();
          if (!old.isEmpty()) route.name = name;
          toast("Playlist tersimpan");
          draw(true);
        };
    add(l, pill(R.drawable.v_check, "Simpan", true, save), FULL, 46);
    ed.setOnEditorActionListener(
        (v, k, e) -> {
          save.run();
          return true;
        });
    keyboard(ed);
  }

  void saveMotion(String id, String uri) {
    SharedPreferences clips = Core.settings("motion");
    String old = clips.getString(id, null);
    clips.edit().putString(id, uri).apply();
    if (old != null && !clips.getAll().containsValue(old) && !Core.id(song).equals(old)) {
      // Keep access to any document also imported as playable audio.
      if (Core.run("get", "id", old).optJSONObject("track") == null) {
        try { getContentResolver().releasePersistableUriPermission(Uri.parse(old),
            Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (SecurityException ignored) {}
      }
    }
    draw(true);
  }

  void player() {
    LinearLayout bar = block(body, row());
    add(
        bar,
        button(R.drawable.v_chevron_down, "Kecilkan pemutar", WHITE, 26, 46, this::onBackPressed),
        46,
        46);
    TextView label = text("SEDANG DIPUTAR", 10.8f, WHITE, 8);
    label.setLetterSpacing(.15f);
    LinearLayout now = flex(bar, col());
    block(now, center(label));
    gap(now, 1);
    playerSource = block(now, center(one("", 11, 0xffc8d8f5, 6)));
    tap(now, this::join);
    add(
        bar,
        button(R.drawable.v_ellipsis, "Opsi lagu", WHITE, 25, 46, () -> songMenu(song, "", "")),
        46,
        46);
    int design=experience().getInt("design",0);
    int size = Math.min(design==2?190:420, Math.min(width() - 64, Math.max(166, height() - 472)));
    int corner=design==1?size/2:design==2?12:24;
    gap(body, 12);
    FrameLayout stage = block(body, new FrameLayout(this));
    if (design==2) {
      stage.setBackground(glass(24,alpha(panel,140)));
      stage.setPadding(dp(8),dp(8),dp(8),dp(8));
    }
    ImageView art = frame(stage, cover(song, corner), size, size, Gravity.CENTER);
    art.setElevation(dp(7));
    movingArt = art;
    String clip = Core.settings("motion").getString(currentId, null);
    if (clip != null && canAnimate() && !saver) {
      art.setElevation(0f);
      motion = frame(stage, new MotionCover(this, Uri.parse(clip)), size, size, Gravity.CENTER);
      motion.setElevation(dp(8));
      motion.setOutlineProvider(new ViewOutlineProvider() {
        @Override public void getOutline(View v, Outline o) {
          o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(corner));
        }
      });
      motion.setClipToOutline(true);
      movingArt = null;
    }
    PlayerMotion.swipe(this, art, stage, () -> heart(stage));
    if(design==1) {
      View hub=frame(stage,new View(this),size/5,size/5,Gravity.CENTER);
      hub.setBackground(shape(0xeb10192c,size/10,0x88ffffff));
      hub.setElevation(dp(9));
      View hole=frame(stage,new View(this),size/18,size/18,Gravity.CENTER);
      hole.setBackground(shape(accent,size/20,0xffffffff));
      hole.setElevation(dp(10));
    }
    art.setContentDescription("Buka lirik. Ketuk dua kali untuk menyukai lagu.");
    tap(art, () -> go("lyrics"));
    if (canAnimate() && motion == null) {
      artPlaying = service != null && service.playing;
      float scale = artPlaying ? 1f : .955f;
      art.setScaleX(scale);
      art.setScaleY(scale);
    }
    if (newCover && !pageTransition) enter(stage, coverDirection * 18, 0, .98f, 300);
    coverDirection = 1;
    gap(body, 21);
    LinearLayout info = block(body, row());
    LinearLayout desc = flex(info, col());
    block(desc, one(song.optString("title"), 23, WHITE, 8));
    gap(desc, 3);
    block(desc, one(song.optString("artist"), 15, SOFT, 6));
    gap(info, 8);
    boolean loved = song.optBoolean("liked");
    add(
        info,
        button(
            loved ? R.drawable.v_love : R.drawable.v_heart,
            loved ? "Lepas favorit" : "Favorit",
            loved ? 0xffff90b6 : WHITE,
            25,
            46,
            () -> {
              Core.change("like", "id", currentId);
              draw(true);
            }),
        46,
        46);
    favoriteButton=(ImageView)info.getChildAt(info.getChildCount()-1);
    gap(body, 13);
    seek = experience().getBoolean("wave",true)?new ListeningViews.Wave(this,accent):new SeekBar(this);
    seek.setMax(seek instanceof ListeningViews.Wave ? 10000 : 1000);
    seek.setProgressTintList(ColorStateList.valueOf(accent));
    seek.setThumbTintList(ColorStateList.valueOf(accent));
    seek.setPadding(dp(7), 0, dp(7), 0);
    seek.setContentDescription("Posisi lagu");
    add(body, seek, FULL, 40);
    seek.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onStartTrackingTouch(SeekBar b) {
            sliding = true;
          }

          public void onStopTrackingTouch(SeekBar b) {
            sliding = false;
            if (b != seek) return;
            if (b instanceof ListeningViews.Wave wave && wave.cancelled) {
              progress();
              return;
            }
            if (service != null && service.ready && currentId.equals(Core.id(service.song)))
              service.seek(PlaybackPolicy.scalePosition(b.getProgress(), b.getMax(), service.length()));
          }

          public void onProgressChanged(SeekBar b, int v, boolean user) {
            if (user && service != null)
              elapsed.setText(Core.time(PlaybackPolicy.scalePosition(v, b.getMax(), service.length())));
          }
        });
    LinearLayout times = block(body, row());
    elapsed = flex(times, text("0:00", 12, SOFT, 7));
    total = add(times, text(Core.time(song.optInt("ms")), 12, SOFT, 7), WRAP, WRAP);
    gap(body, 7);
    LinearLayout controls = block(body, row());
    controls.setGravity(Gravity.CENTER);
    controls.setBackground(glass(40, alpha(panel, 115)));
    pad(controls, width() >= 340 ? 10 : 3, 7);
    boolean sh = state.optBoolean("shuffle");
    add(
        controls,
        button(
            R.drawable.v_shuffle,
            "Acak",
            sh ? accent : MUTED,
            22,
            44,
            () -> {
              JSONObject s = Core.change("shuffle");
              if (service != null) service.cancelNext();
              toast(s.optBoolean("shuffle") ? "Acak cerdas aktif" : "Mode acak mati");
              draw(true);
            }),
        44,
        44);
    add(controls, new Space(this), 0, 1, 1);
    add(
        controls,
        button(R.drawable.v_skip_back, "Sebelumnya", WHITE, 26, 48, () -> skip("prev")),
        48,
        48);
    add(controls, new Space(this), 0, 1, 1);
    playKey = button(R.drawable.v_play, "Putar", INK, 30, 66, this::toggle);
    playKey.setBackground(gradient(0xffe2f6ff, accent, 36));
    playKey.setElevation(dp(5));
    setPlayIcon(playKey);
    add(controls, playKey, 66, 66);
    add(controls, new Space(this), 0, 1, 1);
    add(
        controls,
        button(R.drawable.v_skip_forward, "Berikutnya", WHITE, 26, 48, () -> skip("next")),
        48,
        48);
    add(controls, new Space(this), 0, 1, 1);
    int repeat = state.optInt("repeat");
    add(
        controls,
        button(
            repeat == 2 ? R.drawable.v_repeat_1 : R.drawable.v_repeat,
            "Ulangi",
            repeat == 0 ? MUTED : accent,
            22,
            44,
            () -> {
              int mode = Core.change("repeat").optInt("repeat");
              if (service != null) service.cancelNext();
              toast(new String[] {"Pengulangan mati", "Ulang semua lagu", "Ulang satu lagu"}[mode]);
              draw(true);
            }),
        44,
        44);
    gap(body, 18);
    LinearLayout band = add(body, row(), FULL, 48);
    pad(band, 15, 0);
    band.setBackground(glass(24, alpha(accent, 18)));
    add(band, icon(R.drawable.v_text_quote, accent, 20), 20, 20);
    gap(band, 10);
    lyricHint = flex(band, one("Lihat lirik", 13.5f, accent, 7));
    add(band, icon(R.drawable.v_chevron_right, accent, 18), 18, 18);
    tap(band, () -> go("lyrics"));
    gap(body, 12);
    LinearLayout options = block(body, row());
    special(options, R.drawable.v_sliders_horizontal, "Suara", this::soundMenu);
    special(options,R.drawable.v_sparkles,"Space",this::ambientMode);
    special(
        options,
        R.drawable.v_moon,
        state.optLong("sleep") > 0 ? "Aktif" : "Timer",
        this::timer);
    special(options, R.drawable.v_list_music, "Antrean", () -> go("queue"));
    special(options, R.drawable.v_share_2, "Bagikan", () -> shareOptions(song));
    JSONObject up = Core.run("nextUp").optJSONObject("track");
    if (up != null) {
      gap(body, 18);
      section(body, "Berikutnya", "Antrean", () -> go("queue"));
      LinearLayout next = block(body, row());
      pad(next, 10, 10);
      next.setBackground(shape(panel, 17, 0));
      add(next, cover(up, 10), 45, 45);
      gap(next, 12);
      LinearLayout note = flex(next, col());
      block(note, one(up.optString("title"), 14, WHITE, 8));
      block(note, one(up.optString("artist"), 12, SOFT, 5));
      add(next, icon(R.drawable.v_list_ordered, accent, 21), 21, 21);
      tap(next, () -> go("queue"));
    }
  }

  void special(LinearLayout bar, int glyph, String label, Runnable f) {
    LinearLayout item = add(bar, col(), 0, 54, 1);
    item.setGravity(Gravity.CENTER);
    add(item, icon(glyph, SOFT, 22), 22, 22);
    gap(item, 5);
    add(item, one(label, 11, SOFT, 7), WRAP, WRAP);
    tap(item, f);
  }

  void reorder(int index) {
    LinearLayout l = sheet("Urutkan antrean");
    if (index > 0)
      option(l, R.drawable.v_list_ordered, "Geser ke atas", "", () -> moveSong(index, index - 1));
    if (index + 1 < Core.state().optInt("queue"))
      option(l, R.drawable.v_list_ordered, "Geser ke bawah", "", () -> moveSong(index, index + 1));
    option(
        l,
        R.drawable.v_list_end,
        "Pindahkan ke akhir",
        "",
        () -> moveSong(index, Core.state().optInt("queue") - 1));
  }

  void moveSong(int i, int to) {
    Core.change("moveQ", "value", i, "to", to);
    if (service != null) service.cancelNext();
    route.offset = (to / 48) * 48;
    draw(true);
  }

  void queue() {
    LinearLayout head = header("Antrean", true);
    add(
        head,
        button(
            R.drawable.v_trash_2,
            "Bersihkan antrean",
            SOFT,
            21,
            44,
            () -> {
              LinearLayout l = sheet("Bersihkan antrean?");
              option(
                  l,
                  R.drawable.v_check,
                  "Sisakan lagu aktif",
                  "Playlist dan file tetap utuh",
                  () -> {
                    Core.change("clearQ");
                    if (service != null) service.cancelNext();
                    route.offset = route.scroll = 0;
                    draw(false);
                  });
            }),
        44,
        44);
    block(body, text("Tekan lama lagu untuk menggeser urutannya.", 12, SOFT, 6));
    int current = state.optInt("index"), n = state.optInt("queue");
    TextView jump =
        text("Lagu " + (current + 1) + " dari " + n + "  ·  Tampilkan posisi", 13, accent, 7);
    add(body, jump, FULL, 38);
    tap(
        jump,
        () -> {
          route.offset = (current / 48) * 48;
          route.scroll = 0;
          draw(false);
          viewport.post(() -> viewport.scrollTo(0, dp((current % 48) * 67)));
        });
    JSONArray items =
        Core.run("browse", "src", "queue", "limit", 48, "offset", route.offset)
            .optJSONArray("items");
    drawSongs(body, items, "queue", "", "", route.offset);
    pages(body, n, 48);
  }

  static final String[] ICON_NAMES = {"Bluesic", "Vinil ungu", "Gelombang hijau"};
  static final String[] ICON_CLASSES = {"LaunchBlue", "LaunchDusk", "LaunchMint"};

  ComponentName launcher(int i) {
    return new ComponentName(
        this, MainActivity.class.getPackage().getName() + "." + ICON_CLASSES[i]);
  }

  int iconIndex() {
    for (int i = 1; i < 3; i++)
      if (getPackageManager().getComponentEnabledSetting(launcher(i))
          == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return i;
    return 0;
  }

  void chooseIcon() {
    LinearLayout l = sheet("Ikon aplikasi");
    int current = iconIndex();
    block(
        l,
        text(
            "Ikon di layar utama bisa memerlukan beberapa saat untuk berubah. Beberapa peluncur"
                + " memindahkan pintasan saat ikon berganti.",
            13,
            SOFT,
            5));
    int[] icons = {R.mipmap.ic_launcher, R.mipmap.ic_dusk, R.mipmap.ic_mint};
    for (int i = 0; i < 3; i++) {
      int chosen = i;
      LinearLayout item = add(l, row(), FULL, 67);
      ImageView img = new ImageView(this);
      img.setImageResource(icons[i]);
      add(item, img, 44, 44);
      gap(item, 12);
      flex(item, one(ICON_NAMES[i], 15, WHITE, 8));
      if (current == i) add(item, icon(R.drawable.v_check, accent, 20), 20, 20);
      tap(
          item,
          () -> {
            closeSheet();
            if (chosen == current) return;
            try {
              android.content.pm.PackageManager pm = getPackageManager();
              pm.setComponentEnabledSetting(
                  launcher(chosen),
                  android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                  android.content.pm.PackageManager.DONT_KILL_APP);
              for (int k = 0; k < 3; k++)
                if (k != chosen)
                  pm.setComponentEnabledSetting(
                      launcher(k),
                      android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                      android.content.pm.PackageManager.DONT_KILL_APP);
              draw(true);
              toast("Ikon diperbarui.");
            } catch (Exception e) {
              toast("Peluncur tidak mendukung pergantian ikon.");
            }
          });
    }
  }

  void settings() {
    header("Pengaturan", true);
    section(body,"Pengalaman mendengar",null,null);
    experienceOptions(body);
    section(body, "Tampilan", null, null);
    rowEntry(body, R.drawable.v_disc_3, "Ikon aplikasi", ICON_NAMES[iconIndex()], this::chooseIcon);
    rowEntry(
        body,
        R.drawable.v_type,
        "Jenis huruf",
        FONTS[state.optInt("font")],
        () -> choices("Jenis huruf", "font", FONTS, state.optInt("font")));
    rowEntry(
        body,
        R.drawable.v_palette,
        "Warna dari sampul",
        state.optBoolean("ambient") ? "Aktif" : "Mati",
        () -> {
          Core.change("ambient");
          draw(true);
        });
    LinearLayout chips = rail(body);
    for (int i = 0; i < THEMES.length; i++) {
      int v = i;
      boolean sel = i == state.optInt("theme");
      LinearLayout p =
          pill(
              sel ? R.drawable.v_check : 0,
              THEMES[i],
              sel,
              () -> {
                Core.change("theme", "value", v);
                colors();
                draw(true);
              });
      if (sel) p.setBackground(shape(THEMEC[i], 22, 0));
      add(chips, p, WRAP, 42);
      gap(chips, 7);
    }
    gap(body, 10);
    rowEntry(
        body,
        R.drawable.v_disc_3,
        "Animasi dan efek kaca",
        state.optBoolean("still") ? "Mati" : "Aktif",
        () -> {
          Core.change("still");
          draw(true);
        });
    rowEntry(
        body,
        R.drawable.v_text_quote,
        "Lirik di layar kunci",
        state.optBoolean("lockLyrics") ? "Aktif untuk lirik bertanda waktu" : "Mati",
        () -> {
          Core.change("lockLyrics");
          syncSettings();
        });
    gap(body, 11);
    section(body, "Pemutaran", null, null);
    audioOptions(body);
    rowEntry(
        body,
        R.drawable.v_sliders_horizontal,
        "Equalizer",
        TONES[state.optInt("tone")],
        this::equalizer);
    rowEntry(body, R.drawable.v_gauge, "Kecepatan", RATES[state.optInt("speedIndex")], this::speed);
    rowEntry(body, R.drawable.v_moon, "BlueSleep · Timer tidur", timerLabel(), this::timer);
    gap(body, 11);
    rowEntry(
        body,
        R.drawable.v_alarm_clock,
        "Alarm musik",
        "Konfirmasi di aplikasi Jam",
        () -> alarm(song));
    section(body, "Koleksi dan berbagi", null, null);
    rowEntry(body, R.drawable.v_qr_code, "Pindah playlist", "Lewat QR, tanpa server", this::qrMenu);
    rowEntry(
        body,
        R.drawable.v_import,
        "Impor playlist",
        "Tautan publik atau file ekspor",
        () -> importDialog(""));
    rowEntry(
        body,
        R.drawable.v_save,
        "Ekspor favorit",
        "Daftar judul dan artis dalam CSV",
        () -> exportList("fav", "Favorit"));
    rowEntry(
        body,
        R.drawable.v_users,
        "Akun YouTube Music",
        YtAccount.status(this),
        () -> YtAccount.menu(this, () -> draw(true)));
    rowEntry(body, R.drawable.v_users, "Dengar bareng", "Gabung dengan kode teman", this::join);
    rowEntry(
        body,
        R.drawable.v_audio_lines,
        "Pengenalan lagu",
        "Lewat aplikasi di HP",
        this::recognition);
    section(body, "Musik di HP", null, null);
    rowEntry(
        body,
        R.drawable.v_refresh_cw,
        "Pindai ulang",
        state.optInt("count") + " lagu terdaftar",
        this::requestMusic);
    rowEntry(
        body,
        R.drawable.v_file_music,
        "Pilih file audio",
        "Gunakan pemilih dokumen Android",
        this::pickAudio);
    rowEntry(
        body,
        R.drawable.v_chart_no_axes_column_increasing,
        "Statistik musik",
        "",
        () -> go("stats"));
    gap(body, 18);
    block(body, text("Bluesic 3.1  ·  Rust + Android", 13, accent, 8));
    gap(body, 6);
    block(
        body,
        text(
            "Pemutar tetap aktif saat kamu berpindah aplikasi atau mengunci layar. Koleksi dan"
                + " riwayat disimpan di HP. Pencarian online memakai YouTube Music. Sumber tambahan opsional meliputi Apple Music, Deezer, dan Openverse."
                + " Bila perlu, kata kunci dikirim ke Google untuk saran ejaan. Lirik dan impor"
                + " tautan hanya diminta saat kamu memilihnya.",
            13,
            SOFT,
            5));
  }

  void stats() {
    if(service!=null && service.playing)service.accountTime();
    header("Profil & rekap", true);
    profileCard();
    recapCard();
    int plays = state.optInt("plays"), streak = state.optInt("streak");
    LinearLayout hero = block(body, col());
    pad(hero, 20, 19);
    hero.setBackground(gradient(glow, panel, 23));
    block(hero, text("TOTAL PEMUTARAN", 11, accent, 8));
    gap(hero, 6);
    block(hero, text(plays + " kali", 30, WHITE, 8));
    gap(hero, 5);
    block(
        hero,
        text(
            state.optInt("today") + " hari ini  ·  " + streak + " hari berturut-turut",
            13,
            SOFT,
            6));
    gap(hero, 20);
    JSONArray days = state.optJSONArray("days");
    int maximum = 1;
    for (int i = 0; i < 7; i++) maximum = Math.max(maximum, days.optInt(i));
    LinearLayout chart = add(hero, row(), FULL, 104);
    chart.setGravity(Gravity.BOTTOM);
    String[] labels = {"Min", "Sen", "Sel", "Rab", "Kam", "Jum", "Sab"};
    int today = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - 1;
    for (int i = 0; i < 7; i++) {
      LinearLayout cell = add(chart, col(), 0, 104, 1);
      cell.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
      add(cell, one("" + days.optInt(i), 10, SOFT, 7), WRAP, WRAP);
      gap(cell, 5);
      View bar = new View(this);
      bar.setBackground(shape(i == 6 ? accent : alpha(accent, 125), 7, 0));
      add(cell, bar, 16, 4 + (days.optInt(i) * 56 / maximum));
      gap(cell, 7);
      add(cell, one(labels[(today + 1 + i) % 7], 11, WHITE, 7), WRAP, WRAP);
    }
    gap(body, 20);
    section(
        body,
        "30 hari terakhir",
        "Bagikan",
        () ->
            share(
                "Rekap Bluesic • "
                    + state.optInt("month")
                    + " kali putar dalam "
                    + state.optInt("activeDays")
                    + " hari aktif. Rekor berjalan "
                    + streak
                    + " hari."));
    block(
        body,
        text(
            state.optInt("month")
                + " kali diputar  ·  "
                + state.optInt("activeDays")
                + " hari aktif",
            16,
            WHITE,
            7));
    gap(body, 18);
    section(body, "Paling sering diputar", null, null);
    JSONArray items = Core.run("browse", "src", "top", "limit", 10).optJSONArray("items");
    if (items.length() == 0)
      block(body, text("Putar musik dari HP untuk mulai mencatat statistik.", 14, SOFT, 5));
    else drawSongs(body, items, "top", "", "", 0);
  }

  void syncSettings() {
    if (service != null) service.updateSettings();
    draw(true);
  }

  void soundMenu() {
    LinearLayout s = sheet("Suara");
    audioOptions(s);
    option(
        s,
        R.drawable.v_sliders_horizontal,
        "Equalizer",
        TONES[state.optInt("tone")],
        this::equalizer);
    option(s, R.drawable.v_gauge, "Kecepatan", RATES[state.optInt("speedIndex")], this::speed);
  }

  void equalizer() {
    choices("Equalizer", "tone", TONES, state.optInt("tone"));
  }

  void speed() {
    choices("Kecepatan", "speed", RATES, state.optInt("speedIndex"));
  }

  void choices(String title, String op, String[] items, int selected) {
    LinearLayout l = sheet(title);
    for (int i = 0; i < items.length; i++) {
      int k = i;
      option(
          l,
          k == selected ? R.drawable.v_check : R.drawable.v_audio_lines,
          items[i],
          "",
          () -> {
            Core.change(op, "value", k);
            if (op.equals("font")) {
              regular = font(500);
              bold = font(680);
              heavy = font(800);
              draw(true);
              return;
            }
            syncSettings();
          });
    }
  }

  String timerLabel() {
    long left = state.optLong("sleep") - System.currentTimeMillis();
    return left > 0 ? ("Sisa " + ((left + 59999) / 60000) + " menit") : "Mati";
  }

  void timer() {
    LinearLayout l = sheet("BlueSleep");
    block(l,text("Volume mengecil perlahan selama 30 detik terakhir.",14,SOFT,5));
    for (int minutes : new int[] {10, 15, 30, 45, 60, 90, 0}) {
      option(
          l,
          minutes == 0 ? R.drawable.v_x : R.drawable.v_timer,
          minutes == 0 ? "Matikan" : minutes + " menit",
          "",
          () -> {
            Core.run(
                "timer",
                "until",
                minutes == 0 ? 0L : System.currentTimeMillis() + minutes * 60000L);
            syncSettings();
            toast(minutes == 0 ? "Timer mati" : "Pemutaran berhenti dalam " + minutes + " menit.");
          });
    }
  }

  void lyrics() {
    if (service != null) lyricRevision = service.lyricRevision;
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    LinearLayout head = header("Lirik", true);
    add(head, button(R.drawable.v_languages, "Terjemahkan lirik", accent, 22, 44,
        () -> translationMenu(null)), 44, 44);
    add(
        head,
        button(R.drawable.v_ellipsis, "Pilihan lirik", WHITE, 23, 44, this::lyricMenu),
        44,
        44);
    LinearLayout label = block(body, row());
    add(label, cover(song, 12), 48, 48);
    gap(label, 12);
    LinearLayout meta = flex(label, col());
    block(meta, one(song.optString("title"), 15, WHITE, 8));
    block(meta, one(song.optString("artist"), 13, SOFT, 5));
    playKey = button(R.drawable.v_play, "Putar", INK, 21, 44, this::toggle);
    setPlayIcon(playKey);
    playKey.setBackground(shape(accent, 24, 0));
    add(label, playKey, 44, 44);
    gap(body, 18);
    JSONArray lines = Core.run("lines").optJSONArray("lines");
    if (lines == null || lines.length() == 0) {
      gap(body, 24);
      boolean looking = service != null && service.findingLyrics && currentId.equals(Core.id(service.song));
      block(body, text(looking ? "Mencari lirik otomatis…" : "Belum ada lirik", 22, WHITE, 8));
      gap(body, 9);
      block(
          body,
          text(
              "Pilih file .lrc untuk mengikuti waktu lagu atau .txt untuk lirik biasa. Pencarian"
                  + " online mengirim judul dan artis ke LRCLIB.",
              14,
              SOFT,
              5));
      gap(body, 22);
      add(
          body,
          pill(R.drawable.v_file_music, "Pilih file lirik", true, this::pickLyrics),
          FULL,
          47);
      gap(body, 10);
      add(
          body,
          pill(
              R.drawable.v_search,
              loadingLyrics ? "Mencari…" : "Cari di LRCLIB",
              false,
              this::findLyrics),
          FULL,
          47);
      return;
    }
    if (lines.optJSONObject(0).optInt("ms") < 0)
      block(body, text("Lirik teks · Gulir untuk membaca", 13, SOFT, 6));
    following = true;
    words = new ScrollView(this);
    add(body, words, FULL, Math.max(220, height() - 216));
    lyricList = col();
    words.addView(lyricList);
    pad(lyricList, 4, 10);
    for (int i = 0; i < lines.length(); i++) {
      JSONObject line = lines.optJSONObject(i);
      int ms = line.optInt("ms");
      String original = line.optString("text");
      TextView tx = text("", 21, ms < 0 ? WHITE : SOFT, 8);
      tx.setTag(original);
      tx.setText(lyricText(original));
      pad(tx, 0, 9);
      if (ms >= 0)
        tap(
            tx,
            () -> {
              if (service != null) {
                service.seek(ms+service.lyricOffset());
                following = true;
                lastLine = -2;
              }
            });
      tx.setOnLongClickListener(
          v -> {
            translate(line.optString("text"));
            return true;
          });
      block(lyricList, tx);
    }
    words.setOnTouchListener(
        (v, e) -> {
          if (e.getActionMasked() == MotionEvent.ACTION_MOVE && following) {
            following = false;
            motionLyrics.stop();
          }
          return false;
        });
    if (lines.optJSONObject(0).optLong("ms") >= 0) {
      TextView sync = center(text("Ikuti baris aktif", 13, accent, 8));
      add(body, sync, FULL, 42);
      tap(
          sync,
          () -> {
            following = true;
            lastLine = -2;
            progress();
          });
    }
  }

  void lyricMenu() {
    LinearLayout l = sheet("Sumber lirik");
    option(l,R.drawable.v_clock,"Waktu lirik","Geser waktu untuk lagu ini",this::adjustTiming);
    option(
        l,
        R.drawable.v_languages,
        "Terjemahkan baris aktif",
        "Atau tekan lama satu baris",
        this::translate);
    option(l, R.drawable.v_file_music, "Pilih LRC atau TXT", "", this::pickLyrics);
    option(l, R.drawable.v_search, "Cari di LRCLIB", "Kirim judul dan artis", this::findLyrics);
    option(
        l,
        R.drawable.v_trash_2,
        "Lepas lirik",
        "File aslinya tetap di HP",
        () -> {
          Core.putLyrics(currentId, "");
          Core.loadLyrics(currentId);
          draw(false);
        });
  }

  void pickLyrics() {
    lyricId = currentId;
    pick(LRC, "*/*");
  }

  void findLyrics() {
    if (loadingLyrics) return;
    loadingLyrics = true;
    String id = currentId;
    JSONObject track = song;
    draw(false);
    MediaFiles.NETWORK.execute(
        () -> {
          try {
            JSONArray choices = MediaFiles.versions(track);
            main.post(
                () -> {
                  if (isDestroyed()) return;
                  loadingLyrics = false;
                  chooseLyrics(id, choices);
                });
          } catch (Exception e) {
            main.post(
                () -> {
                  if (isDestroyed()) return;
                  loadingLyrics = false;
                  toast("LRCLIB tidak terhubung. Kamu bisa memilih file sendiri.");
                  draw(true);
                });
          }
        });
  }

  void applyLyrics(String id, String raw) {
    if (isDestroyed() || !id.equals(currentId)) return;
    if (raw.trim().isEmpty() || raw.indexOf('\0') >= 0 || raw.indexOf('\ufffd') >= 0) {
      toast("Lirik tidak cocok atau tidak terbaca.");
      draw(true);
      return;
    }
    JSONArray data = Core.run("loadLrc", "data", raw).optJSONArray("lines");
    if (data != null && data.length() > 0) {
      Core.putLyrics(id, raw);
      toast("Lirik tersimpan untuk lagu ini.");
    } else {
      Core.loadLyrics(id);
      toast("File tidak berisi lirik.");
    }
    draw(false);
  }

  final Runnable downloadPoll = this::refreshDownloads;

  void refreshDownloads() {
    if (checking || isDestroyed()) return;
    main.removeCallbacks(downloadPoll);
    if (Streams.pending(this).getAll().isEmpty()) return;
    checking = true;
    Context app = getApplicationContext();
    MediaFiles.DISK.execute(
        () -> {
          int changed = Streams.refresh(app);
          main.post(
              () -> {
                checking = false;
                if (isDestroyed() || !active) return;
                if (changed != 0) {
                  toast(
                      changed < 0
                          ? "Ada unduhan yang gagal. Periksa sumber audio."
                          : "Musik tersimpan di Unduhan");
                  if (page("search")) results();
                  else draw(true);
                }
                if (!Streams.pending(app).getAll().isEmpty()) main.postDelayed(downloadPoll, 3000);
              });
        });
  }

  void offline(JSONObject track) {
    if (track.optBoolean("offline")) {
      LinearLayout box = sheet("Hapus salinan offline?");
      block(box, text(track.optString("title"), 15, SOFT, 6));
      option(
          box,
          R.drawable.v_trash_2,
          "Hapus dari unduhan",
          "Favorit dan playlist tetap ada",
          () -> {
            Streams.forget(this, track);
            if (page("search")) results();
            else draw(true);
          });
      return;
    }
    toast(Streams.save(this, track));
    refreshDownloads();
  }

  void addLink() {
    LinearLayout l = sheet("Tambahkan ke Bluesic");
    option(l, R.drawable.v_link, "Tautan audio", "Alamat file musik HTTPS", () -> streamDialog(""));
    option(
        l, R.drawable.v_import, "Impor playlist", "Dari tautan atau file", () -> importDialog(""));
    option(
        l,
        R.drawable.v_file_music,
        "File musik",
        "Dari perangkat atau penyimpanan awan",
        this::pickAudio);
    option(l, R.drawable.v_users, "Dengar bareng", "Masukkan kode dari teman", this::join);
  }

  void legacyLink(JSONObject t) {
    LinearLayout l = sheet(t.optString("title"));
    block(
        l,
        text(
            "Ini tautan video lama. Cari file audionya agar bisa diputar saat layar terkunci.",
            14,
            SOFT,
            5));
    option(
        l,
        R.drawable.v_search,
        "Cari di koleksi",
        "",
        () -> {
          online = false;
          query = t.optString("title");
          tab("search");
        });
    option(l, R.drawable.v_file_music, "Pilih file musik", "", this::pickAudio);
    option(
        l,
        R.drawable.v_external_link,
        "Lihat video di aplikasi asal",
        "",
        () -> external("https://youtu.be/" + Core.id(t).substring(3)));
  }

  void streamDialog(String url) {
    LinearLayout l = sheet("Tautan audio");
    block(
        l,
        text(
            "Pakai alamat HTTPS langsung ke file audio yang kamu punya izin untuk putar. Alamat"
                + " disimpan di HP. Hindari tautan berisi sandi atau token.",
            13,
            SOFT,
            5));
    gap(l, 14);
    EditText link = add(l, input("https://…/musik.mp3", url), FULL, 50);
    link.setFilters(new InputFilter[] {new InputFilter.LengthFilter(2048)});
    gap(l, 10);
    EditText title = add(l, input("Judul lagu", ""), FULL, 50);
    gap(l, 10);
    EditText artist = add(l, input("Artis (opsional)", ""), FULL, 50);
    gap(l, 16);
    add(
        l,
        pill(
            R.drawable.v_play,
            "Simpan dan putar",
            true,
            () -> {
              String id = link.getText().toString().trim();
              if (!Streams.valid(id)) {
                link.setError("Pakai alamat langsung MP3, M4A, AAC, OGG, OPUS, WAV, atau FLAC.");
                return;
              }
              String name = title.getText().toString().trim();
              if (name.isEmpty()) name = Uri.parse(id).getLastPathSegment();
              String author = artist.getText().toString().trim();
              if (author.isEmpty()) author = Uri.parse(id).getHost();
              JSONObject saved = Core.change("stream", "id", id, "name", name, "artist", author);
              if (saved.has("error")) {
                link.setError(saved.optString("error"));
                return;
              }
              closeSheet();
              if (query.startsWith("https://")) query = "";
              go("library", "streams", "");
              play("streams", "", "", id, false);
            }),
        FULL,
        46);
  }

  void importDialog(String link) {
    LinearLayout l = sheet("Impor playlist");
    block(
        l,
        text(
            "Bluesic mencocokkan judul dan artis dengan lagu di HP, unduhan, dan tautan tersimpan."
                + " Isi playlist publik bisa terbatas.",
            13,
            SOFT,
            5));
    gap(l, 14);
    EditText name = add(l, input("Nama playlist baru", ""), FULL, 52);
    gap(l, 10);
    EditText url = add(l, input("Tautan Spotify atau Apple Music", link), FULL, 52);
    gap(l, 14);
    add(
        l,
        pill(
            R.drawable.v_link,
            "Baca daftar dari tautan",
            true,
            () -> {
              String meta = PlaylistIO.metadata(url.getText().toString().trim());
              if (meta == null) {
                url.setError("Gunakan tautan lengkap playlist atau album publik.");
                return;
              }
              importName = name.getText().toString().trim();
              closeSheet();
              readList(null, meta);
            }),
        FULL,
        46);
    gap(l, 12);
    add(
        l,
        pill(
            R.drawable.v_file_music,
            "Pilih file playlist",
            false,
            () -> {
              importName = name.getText().toString().trim();
              closeSheet();
              pick(IMPORT, "*/*");
            }),
        FULL,
        46);
    gap(l, 10);
    block(
        l,
        text(
            "Format CSV, M3U dengan judul, TXT (Artis - Judul), atau JSON ekspor Spotify. Maksimal"
                + " 5.000 entri.",
            12,
            SOFT,
            5));
  }

  void readList(Uri uri, String link) {
    String name = importName;
    toast("Membaca playlist…");
    MediaFiles.NETWORK.execute(
        () -> {
          try {
            String data =
                uri == null
                    ? MediaFiles.text(link, 4500000)
                    : new String(
                        MediaFiles.read(getContentResolver().openInputStream(uri), 4500000),
                        StandardCharsets.UTF_8);
            JSONArray items = Core.run("parseList", "data", data).optJSONArray("items");
            if (items == null || items.length() == 0) throw new java.io.IOException();
            reviewList(items, name);
          } catch (Exception ex) {
            main.post(
                () -> {
                  if (!isDestroyed())
                    toast("Daftar tidak terbaca. Coba ekspor CSV berisi Title dan Artist.");
                });
          }
        });
  }

  void exportList(String src, String name) {
    MediaFiles.DISK.execute(
        () -> {
          String encoded = PlaylistIO.csv(src, name);
          main.post(
              () -> {
                if (!isDestroyed()) {
                  exportText = encoded;
                  saveAs(EXPORT, "text/csv", "Bluesic-" + name + ".csv");
                }
              });
        });
  }

  void saveAs(int code, String mime, String name) {
    try {
      startActivityForResult(
          new Intent(Intent.ACTION_CREATE_DOCUMENT)
              .addCategory(Intent.CATEGORY_OPENABLE)
              .setType(mime)
              .putExtra(Intent.EXTRA_TITLE, name),
          code);
    } catch (Exception e) {
      toast("Pemilih folder tidak tersedia.");
    }
  }

  void saveResult(int code, Uri to) {
    Bitmap current = poster;
    String data = exportText;
    MediaFiles.DISK.execute(
        () -> {
          try (java.io.OutputStream out = getContentResolver().openOutputStream(to, "w")) {
            if (code == POSTER) {
              if (current == null || !current.compress(Bitmap.CompressFormat.PNG, 100, out))
                throw new java.io.IOException();
            } else out.write(data.getBytes(StandardCharsets.UTF_8));
            main.post(() -> toast("Berkas tersimpan."));
          } catch (Exception e) {
            main.post(() -> toast("Tidak bisa menyimpan. Pilih folder lain."));
          }
        });
  }

  void posterOptions(JSONObject s) {
    posterSong = s;
    LinearLayout l = sheet("Poster lagu");
    option(l, R.drawable.v_image, "Pakai sampul", "", () -> renderPoster(s, null, false));
    option(
        l,
        R.drawable.v_user_round,
        "Pakai foto sendiri",
        "Hapus latar polos secara otomatis",
        () -> pick(PHOTO, "image/*"));
  }

  void renderPoster(JSONObject s, Uri photo, boolean circle) {
    if (s == null) return;
    String id = Core.id(s);
    Bitmap fallback = asset("mood" + Math.floorMod(id.hashCode(), 4) + ".webp");
    MediaFiles.COVERS.execute(
        () -> {
          try {
            Bitmap cover =
                photo != null
                    ? MediaFiles.image(
                        MediaFiles.read(getContentResolver().openInputStream(photo), 16000000))
                    : MediaFiles.cover(getApplicationContext(), id);
            if (cover == null && photo != null) throw new java.io.IOException();
            boolean mask = circle;
            if (photo != null && cover != null) {
              int w = cover.getWidth(), h = cover.getHeight();
              int[] pixels = new int[w * h];
              cover.getPixels(pixels, 0, w, 0, 0, w, h);
              if (Core.cutout(pixels, w, h)) {
                cover = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888);
                mask = false;
              }
            }
            Bitmap out =
                Poster.render(s, cover == null ? fallback : cover, heavy, regular, accent, mask);
            main.post(
                () -> {
                  if (isDestroyed()) return;
                  poster = out;
                  LinearLayout l = sheet("Poster lagu");
                  ImageView preview = new ImageView(this);
                  preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
                  preview.setImageBitmap(out);
                  add(l, preview, FULL, Math.max(200, Math.min(410, height() - 230)));
                  gap(l, 14);
                  add(
                      l,
                      pill(
                          R.drawable.v_download,
                          "Simpan PNG",
                          true,
                          () -> {
                            closeSheet();
                            saveAs(
                                POSTER,
                                "image/png",
                                "Bluesic-" + System.currentTimeMillis() + ".png");
                          }),
                      FULL,
                      48);
                });
          } catch (Exception ex) {
            main.post(() -> toast("Gunakan foto yang bisa dibaca, maksimal 16 MB."));
          }
        });
  }

  void shareOptions(JSONObject s) {
    LinearLayout l = sheet("Bagikan lagu");
    option(
        l, R.drawable.v_image, "Buat poster", "Simpan gambar 1080 × 1350", () -> posterOptions(s));
    option(l, R.drawable.v_users, "Dengar bareng", "Ruang Wi-Fi atau kode posisi", () -> invite(s));
    option(
        l,
        R.drawable.v_share_2,
        "Bagikan judul dan artis",
        "",
        () -> share(s.optString("title") + " — " + s.optString("artist")));
  }

  void roomActions(LinearLayout l) {
    if (service == null) return;
    ListeningRoom room = service.listening;
    if (room.active()) {
      if (!room.guest) option(l, R.drawable.v_share_2, "Bagikan kode ruang Wi-Fi",
          "Judul, artis dan posisi akan dibagikan", () -> shareRoom(room.code()));
      option(l, R.drawable.v_minus, room.guest ? "Keluar dari ruang" : "Tutup ruang",
          "Lanjutkan pemutaran sendiri", room::leave);
    } else {
      option(l, R.drawable.v_users, "Buat ruang Wi-Fi",
          "Bagikan judul, artis dan posisi secara langsung. Teman perlu lagu yang sama di HP.",
          () -> {
            if (service == null || !service.playing) { toast("Putar lagu dahulu."); return; }
            room.start(null, code -> {
              if (!isDestroyed() && !isFinishing()) shareRoom(code);
            });
          });
    }
  }

  void shareRoom(String code) {
    if (!code.isEmpty()) share("Bluesic · Gabung di Wi-Fi yang sama lewat Koleksi → + → Gabung dengar bareng\n" + code);
  }

  void invite(JSONObject s) {
    if (service != null && service.listening.active()) { join(); return; }
    if (service == null || !service.playing || !currentId.equals(Core.id(s))) {
      toast("Putar lagunya terlebih dahulu.");
      return;
    }
    LinearLayout l = sheet("Dengar bareng");
    roomActions(l);
    section(l, "Sinkron sekali dengan BLU3", null, null);
    block(
        l,
        text(
            "Teman yang punya lagu sama bisa menyusul ke posisi kamu saat ini. Gunakan kecepatan"
                + " normal. Jeda dan perpindahan lagu berikutnya tetap dikontrol di HP"
                + " masing-masing.",
            14,
            SOFT,
            5));
    option(
        l,
        R.drawable.v_share_2,
        "Kirim kode posisi",
        "Berisi judul, artis, dan waktu mulai",
        () -> {
          if (service == null
              || !service.playing
              || !currentId.equals(Core.id(s))
              || Math.abs(service.speed - 1f) > .001f) {
            toast("Putar lagu dengan kecepatan normal.");
            return;
          }
          share(
              "Dengar bareng di Bluesic • "
                  + s.optString("title")
                  + "\nKoleksi › + › Gabung dengar bareng\n"
                  + PlaylistIO.invite(s, service.position()));
        });
    option(l, R.drawable.v_users, "Gabung dengan kode", "", this::join);
  }

  void join() {
    join("");
  }

  void join(String initial) {
    LinearLayout l = sheet("Gabung dengar bareng");
    roomActions(l);
    if (service != null && service.listening.active()) return;
    block(l, text("BLU4 mengikuti host di Wi-Fi yang sama. BLU3 hanya menyamakan posisi sekali.", 13, SOFT, 5));
    EditText code = add(l, input("Tempel kode BLU4 atau BLU3", initial), FULL, 52);
    code.setFilters(new InputFilter[] {new InputFilter.LengthFilter(4096)});
    gap(l, 14);
    add(
        l,
        pill(
            R.drawable.v_play,
            "Gabung",
            true,
            () -> {
              try {
                if (code.getText().toString().contains("BLU4-")) {
                  if (service == null) { toast("Pemutar belum siap."); return; }
                  service.listening.start(code.getText().toString(), ignored -> {});
                  closeSheet();
                  return;
                }
                JSONObject data = PlaylistIO.readInvite(code.getText().toString());
                JSONArray ids =
                    Core.run("matchLocal", "items", new JSONArray().put(data)).getJSONArray("ids");
                if (ids.length() == 0) {
                  code.setError("Lagu ini belum ada di koleksimu.");
                  return;
                }
                String id = ids.getString(0);
                JSONObject song = Core.run("get", "id", id).getJSONObject("track");
                long epoch = data.getLong("anchor"), delta = System.currentTimeMillis() - epoch;
                if (epoch <= 0
                    || delta < -3000
                    || delta > (song.optLong("ms") > 0 ? song.optLong("ms") : 3600000)) {
                  code.setError("Kode kedaluwarsa. Minta kode baru.");
                  return;
                }
                if (service == null) return;
                if (Math.abs(service.speed - 1f) > .001f) {
                  code.setError("Atur kecepatan 1× dan gaya Normal dulu.");
                  return;
                }
                JSONObject q =
                    Core.change(
                        "play", "src", "everything", "id", id, "q", song.optString("title"));
                closeSheet();
                service.startAt(q.getJSONObject("play"), epoch);
                go("player");
              } catch (Exception e) {
                code.setError("Kode tidak terbaca.");
              }
            }),
        FULL,
        47);
  }

  void alarm(JSONObject s) {
    Calendar now = Calendar.getInstance();
    new TimePickerDialog(
            this,
            (view, h, m) -> {
              Intent i =
                  new Intent(android.provider.AlarmClock.ACTION_SET_ALARM)
                      .putExtra(android.provider.AlarmClock.EXTRA_HOUR, h)
                      .putExtra(android.provider.AlarmClock.EXTRA_MINUTES, m)
                      .putExtra(
                          android.provider.AlarmClock.EXTRA_MESSAGE,
                          s == null ? "Bluesic" : s.optString("title"))
                      .putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, false);
              if (s != null && Core.id(s).startsWith("content://")) {
                Uri uri = Uri.parse(Core.id(s));
                i.putExtra(android.provider.AlarmClock.EXTRA_RINGTONE, uri.toString());
                i.setClipData(ClipData.newRawUri("Bluesic", uri));
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
              }
              try {
                startActivity(i);
              } catch (Exception e) {
                toast("Aplikasi Jam tidak mendukung pintasan ini.");
              }
            },
            now.get(Calendar.HOUR_OF_DAY),
            now.get(Calendar.MINUTE),
            true)
        .show();
  }

  void recognition() {
    LinearLayout l = sheet("Kenali musik");
    block(
        l,
        text(
            "Gunakan pengenal lagu di HP. Jika tersedia, layanan tersebut mengelola izin mikrofon."
                + " Bluesic akan menjeda pemutar.",
            14,
            SOFT,
            5));
    option(
        l,
        R.drawable.v_mic,
        "Kenali lewat aplikasi di HP",
        "Memerlukan layanan yang mendukung pencarian lagu",
        () -> {
          try {
            startActivity(new Intent("com.google.android.googlequicksearchbox.MUSIC_SEARCH"));
            if (service != null) service.pause();
          } catch (Exception e) {
            try {
              startActivity(new Intent("com.shazam.android.intent.actions.START_TAGGING"));
              if (service != null) service.pause();
            } catch (Exception ignored) {
              toast("Pengenal lagu yang kompatibel belum tersedia di HP.");
            }
          }
        });
  }

  void chooseLyrics(String id, JSONArray choices) {
    if (isDestroyed() || !id.equals(currentId)) return;
    draw(true);
    LinearLayout l = sheet("Pilih versi lirik");
    int shown = 0;
    for (int i = 0; i < choices.length() && shown < 12; i++) {
      JSONObject v = choices.optJSONObject(i);
      if (v == null) continue;
      String synced = v.isNull("syncedLyrics") ? "" : v.optString("syncedLyrics");
      String plain = v.isNull("plainLyrics") ? "" : v.optString("plainLyrics");
      String content = synced.isEmpty() ? plain : synced;
      if (content.trim().isEmpty() || content.length() > 160000) continue;
      String info =
          v.optString("artistName")
              + "  ·  "
              + Core.time(v.optLong("duration") * 1000)
              + "  ·  "
              + (synced.isEmpty() ? "Teks" : "Sinkron");
      option(
          l,
          R.drawable.v_text_quote,
          v.optString("trackName"),
          info,
          () -> applyLyrics(id, content));
      shown++;
    }
    if (shown == 0) block(l, text("Belum ada versi yang cocok.", 14, SOFT, 5));
    option(l, R.drawable.v_file_music, "Pilih file sendiri", "LRC atau TXT", this::pickLyrics);
  }

  void translate() {
    String line = service == null ? "" : service.currentLine().optString("text");
    if (line.trim().isEmpty()) {
      toast("Pilih baris lirik atau tahan baris yang ingin diterjemahkan.");
      return;
    }
    translate(line);
  }

  CharSequence lyricText(String original) {
    String result = currentId.equals(translatedId) ? translations.get(original) : null;
    if (result == null || result.isEmpty()) return original;
    SpannableString text = new SpannableString(original + "\n" + result);
    text.setSpan(new android.text.style.RelativeSizeSpan(.75f), original.length()+1,
        text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    return text;
  }

  void translate(String line) { translationMenu(line); }

  void translationMenu(String line) {
    String id = currentId;
    LinearLayout l = sheet(line == null ? "Terjemahkan lirik" : "Terjemahkan baris");
    if (line != null) block(l, text(line, 17, WHITE, 7));
    String note = (line == null ? "Kirim semua baris" : "Kirim satu baris") + " ke Google Translate";
    option(l, R.drawable.v_languages, "Bahasa Indonesia", note, () -> translateLyrics(id, line, "id"));
    option(l, R.drawable.v_languages, "Bahasa Inggris", note, () -> translateLyrics(id, line, "en"));
    option(l, R.drawable.v_minus, "Tampilkan lirik asli", "Batalkan terjemahan", () -> {
      translatedId = "";
      translations = Collections.emptyMap();
      draw(true);
    });
  }

  void translateLyrics(String id, String line, String lang) {
    if (!id.equals(currentId) || lyricList == null) return;
    ArrayList<String> lines = new ArrayList<>();
    if (line != null) lines.add(line);
    else for (int i = 0; i < lyricList.getChildCount(); i++)
      lines.add((String)lyricList.getChildAt(i).getTag());
    int job = ++translationJob;
    toast("Menerjemahkan…");
    MediaFiles.NETWORK.execute(() -> {
      try {
        Map<String,String> result = LyricTranslation.translate(lines, batch -> {
          if (job != translationJob) throw new InterruptedException();
          return LyricTranslation.request(batch, lang);
        });
        main.post(() -> {
          if (job != translationJob || !id.equals(currentId)) return;
          if (line != null && translatedId.equals(id)) {
            Map<String,String> combined = new HashMap<>(translations);
            combined.putAll(result);
            translations = combined;
          } else translations = result;
          translatedId = id;
          for (int i = 0; i < lyricList.getChildCount(); i++) {
            TextView view = (TextView)lyricList.getChildAt(i);
            view.setText(lyricText((String)view.getTag()));
          }
          lastLine = -2;
          progress();
        });
      } catch (Exception e) {
        main.post(() -> {
          if (job == translationJob) toast("Terjemahan gagal. Coba lagi atau tahan satu baris.");
        });
      }
    });
  }

  void audioOptions(LinearLayout l) {
    rowEntry(
        l,
        R.drawable.v_audio_waveform,
        "Gaya suara",
        STYLES[state.optInt("style")],
        () -> choices("Gaya suara", "style", STYLES, state.optInt("style")));
    rowEntry(
        l,
        R.drawable.v_waves,
        "Peralihan lagu",
        FADE[state.optInt("fade")],
        () -> choices("Peralihan lagu", "fade", FADE, state.optInt("fade")));
    if (Build.VERSION.SDK_INT >= 28)
      rowEntry(
          l,
          R.drawable.v_volume_2,
          "Penstabil volume",
          state.optBoolean("compressor") ? "Aktif · Kompresor dan pembatas puncak" : "Redam lonjakan saat berganti lagu",
          () -> {
            closeSheet();
            Core.change("compressor");
            syncSettings();
          });
  }

  final TreeMap<Integer, JSONArray> pagesIn = new TreeMap<>();
  int pageCount = 0;

  void qrMenu() {
    LinearLayout l = sheet("Pindah playlist");
    block(
        l,
        text(
            "Buka Bluesic-QR.html dari paket proyek di komputer. Kamu juga bisa bertukar daftar"
                + " dengan HP lain. QR hanya memuat judul dan artis.",
            14,
            SOFT,
            5));
    option(
        l,
        R.drawable.v_image,
        "Baca gambar QR",
        "Pilih foto atau tangkapan layar",
        () -> pick(QR, "image/*"));
    option(
        l,
        R.drawable.v_link,
        "Masukkan kode",
        "Tempel teks dari pemindai QR",
        () -> {
          LinearLayout input = sheet("Kode playlist");
          EditText f = add(input, input("bluesic://playlist?data=…", ""), FULL, 54);
          f.setFilters(new InputFilter[] {new InputFilter.LengthFilter(2300)});
          gap(input, 14);
          add(
              input,
              pill(
                  R.drawable.v_check,
                  "Baca",
                  true,
                  () -> {
                    closeSheet();
                    acceptQr(Core.run("readQr", "data", f.getText().toString().trim()));
                  }),
              FULL,
              47);
        });
    option(
        l,
        R.drawable.v_qr_code,
        "Bagikan favorit",
        "Buat kode untuk daftar favorit",
        () -> sendQr("fav", "Favorit"));
    if (!pagesIn.isEmpty())
      option(
          l,
          R.drawable.v_trash_2,
          "Batalkan impor",
          "Kosongkan bagian QR yang diterima",
          () -> {
            pagesIn.clear();
            pageCount = 0;
          });
  }

  void sendQr(String src, String name) {
    MediaFiles.DISK.execute(() -> showQr(PlaylistIO.csv(src, name), 0));
  }

  void showQr(String csv, int page) {
    JSONObject encoded = Core.run("encodeQr", "data", csv, "page", page);
    int size = encoded.optInt("n");
    if (size < 21) {
      main.post(() -> toast(encoded.optString("error", "Daftar belum bisa dijadikan QR.")));
      return;
    }
    String bits = encoded.optString("bits");
    int unit = Math.max(4, 940 / (size + 8));
    Bitmap out = Bitmap.createBitmap((size + 8) * unit, (size + 8) * unit, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(out);
    canvas.drawColor(Color.WHITE);
    Paint paint = new Paint();
    paint.setColor(Color.BLACK);
    for (int y = 0; y < size; y++)
      for (int x = 0; x < size; x++)
        if (bits.charAt(y * size + x) == '1')
          canvas.drawRect((x + 4) * unit, (y + 4) * unit, (x + 5) * unit, (y + 5) * unit, paint);
    main.post(
        () -> {
          if (isDestroyed()) return;
          int count = encoded.optInt("pages");
          LinearLayout l = sheet("Playlist  ·  " + (page + 1) + " / " + count);
          ImageView image = new ImageView(this);
          image.setScaleType(ImageView.ScaleType.FIT_CENTER);
          image.setImageBitmap(out);
          add(l, image, FULL, Math.min(400, Math.min(width() - 60, Math.max(height() - 260, 190))));
          gap(l, 12);
          block(
              l,
              center(
                  text(
                      encoded.optInt("count")
                          + " dari "
                          + encoded.optInt("total")
                          + " lagu  ·  Judul dan artis",
                      13,
                      SOFT,
                      6)));
          gap(l, 12);
          LinearLayout r = block(l, row());
          if (page > 0)
            add(
                r,
                button(
                    R.drawable.v_chevron_left,
                    "Sebelumnya",
                    accent,
                    22,
                    47,
                    () -> MediaFiles.DISK.execute(() -> showQr(csv, page - 1))),
                47,
                47);
          add(
              r,
              pill(
                  R.drawable.v_save,
                  "Simpan QR",
                  true,
                  () -> {
                    poster = out;
                    saveAs(POSTER, "image/png", "Bluesic-QR-" + (page + 1) + ".png");
                  }),
              0,
              46,
              1);
          if (page + 1 < count)
            add(
                r,
                button(
                    R.drawable.v_chevron_right,
                    "Lanjut",
                    accent,
                    22,
                    47,
                    () -> MediaFiles.DISK.execute(() -> showQr(csv, page + 1))),
                47,
                47);
          option(
              l,
              R.drawable.v_share_2,
              "Kirim sebagai teks",
              "",
              () -> share(encoded.optString("url")));
        });
  }

  void scanImage(Uri uri) {
    MediaFiles.DISK.execute(
        () -> {
          try {
            Bitmap src =
                MediaFiles.image(
                    MediaFiles.read(getContentResolver().openInputStream(uri), 16000000));
            int w = src.getWidth(), h = src.getHeight();
            int[] row = new int[w];
            byte[] gray = new byte[w * h];
            for (int y = 0; y < h; y++) {
              src.getPixels(row, 0, w, 0, y, w, 1);
              for (int x = 0; x < w; x++) {
                int c = row[x];
                gray[y * w + x] = (byte) ((Color.red(c) + 2 * Color.green(c) + Color.blue(c)) / 4);
              }
            }
            JSONObject packet = new JSONObject(Core.scanQr(gray, w, h));
            main.post(() -> acceptQr(packet));
          } catch (Exception ex) {
            main.post(() -> toast("Gambar QR tidak terbaca."));
          }
        });
  }

  void acceptQr(JSONObject packet) {
    if (isDestroyed()) return;
    JSONArray items = packet.optJSONArray("items");
    int page = packet.optInt("page"), total = packet.optInt("pages");
    if (items == null || items.length() == 0 || page < 1 || page > total) {
      toast("Pilih QR playlist yang dibuat Bluesic.");
      return;
    }
    if (total != pageCount) {
      pagesIn.clear();
      pageCount = total;
    }
    pagesIn.put(page, items);
    LinearLayout l = sheet("Playlist dari QR");
    block(l, text(pagesIn.size() + " dari " + total + " bagian diterima.", 15, WHITE, 7));
    gap(l, 10);
    block(
        l,
        text(
            items.optJSONObject(0).optString("title")
                + "  ·  "
                + items.length()
                + " lagu di bagian ini",
            13,
            SOFT,
            6));
    if (pagesIn.size() < total)
      option(
          l,
          R.drawable.v_qr_code,
          "Baca bagian lain",
          "Pilih gambar QR berikutnya",
          () -> pick(QR, "image/*"));
    option(
        l,
        R.drawable.v_import,
        "Cocokkan dengan koleksi",
        "Bagian yang sudah diterima",
        () -> {
          JSONArray all = new JSONArray();
          for (JSONArray part : pagesIn.values())
            for (int i = 0; i < part.length() && all.length() < 5000; i++)
              all.put(part.optJSONObject(i));
          pagesIn.clear();
          pageCount = 0;
          MediaFiles.DISK.execute(() -> reviewList(all, "Dari QR"));
        });
    option(
        l,
        R.drawable.v_x,
        "Batalkan impor",
        "",
        () -> {
          pagesIn.clear();
          pageCount = 0;
        });
  }

  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
    receive(intent);
  }

  void receive(Intent intent) {
    if (intent == null) return;
    String data = null;
    if (Intent.ACTION_VIEW.equals(intent.getAction())) data = intent.getDataString();
    else if (Intent.ACTION_SEND.equals(intent.getAction()))
      data = intent.getStringExtra(Intent.EXTRA_TEXT);
    if (data == null || data.length() > 4096) return;
    String value = data.trim();
    if (value.startsWith("bluesic://playlist?data=")) acceptQr(Core.run("readQr", "data", value));
    else if (value.contains("BLU3-") || value.contains("BLU4-")) join(value);
    else if (PlaylistIO.metadata(value) != null) importDialog(value);
    else if (Streams.valid(value)) streamDialog(value);
    else toast("Pilih kode Bluesic, file audio HTTPS, atau playlist publik yang didukung.");
    setIntent(new Intent(this, MainActivity.class));
  }

  void reviewList(JSONArray items, String name) {
    int matches = Core.run("matchLocal", "items", items).optJSONArray("ids").length();
    main.post(
        () -> {
          if (isDestroyed()) return;
          LinearLayout l = sheet("Hasil impor");
          block(
              l,
              text(matches + " lagu unik cocok dari " + items.length() + " entri.", 16, WHITE, 7));
          gap(l, 10);
          if (matches == 0) {
            option(
                l,
                R.drawable.v_folder_open,
                "Pindai lagu di HP",
                "Lalu ulangi impor",
                this::requestMusic);
            return;
          }
          EditText title =
              add(l, input("Nama playlist", name.isEmpty() ? "Playlist impor" : name), FULL, 50);
          gap(l, 15);
          add(
              l,
              pill(
                  R.drawable.v_check,
                  "Simpan yang cocok",
                  true,
                  () -> {
                    String key = title.getText().toString().trim();
                    if (key.isEmpty()) {
                      title.setError("Beri nama playlist.");
                      return;
                    }
                    JSONObject r = Core.change("matchLocal", "items", items, "name", key);
                    if (r.has("error")) {
                      title.setError(r.optString("error"));
                      return;
                    }
                    closeSheet();
                    go("browse", "list", key);
                  }),
              FULL,
              47);
        });
  }
}
