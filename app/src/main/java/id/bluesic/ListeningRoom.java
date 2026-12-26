package id.bluesic;

import android.net.*;
import android.os.SystemClock;
import android.widget.Toast;
import java.net.Inet4Address;
import java.util.function.Consumer;
import org.json.*;

final class ListeningRoom {
  private final PlayerService service;
  private volatile RoomLink link;
  private volatile int generation;
  boolean guest;
  private String previous = "", target = "";
  private boolean wasPlaying;
  private int missed;
  private long lastSeek;

  ListeningRoom(PlayerService service) { this.service = service; }

  boolean active() { return link != null; }
  String code() { return active() && !guest ? link.invite() : ""; }

  private void message(String text) {
    Toast.makeText(service, text, Toast.LENGTH_LONG).show();
  }

  private LinkAddress wifi() throws Exception {
    ConnectivityManager manager = service.getSystemService(ConnectivityManager.class);
    for (Network network : manager.getAllNetworks()) {
      NetworkCapabilities caps = manager.getNetworkCapabilities(network);
      LinkProperties props = manager.getLinkProperties(network);
      if (props == null || caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue;
      for (LinkAddress ip : props.getLinkAddresses())
        if (ip.getAddress() instanceof Inet4Address && ip.getAddress().isSiteLocalAddress()) return ip;
    }
    throw new java.io.IOException();
  }

  void start(String invite, Consumer<String> ready) {
    if (Math.abs(service.speed - 1f) > .001f) {
      message("Pilih kecepatan 1× dan gaya Normal.");
      return;
    }
    leave();
    int session = generation;
    new Thread(() -> {
      try {
        LinkAddress address = wifi();
        RoomLink connection = new RoomLink(address.getAddress(), invite, address.getPrefixLength());
        if (generation != session) { connection.close(); return; }
        service.handler.post(() -> {
          if (generation != session) { connection.close(); return; }
          link = connection;
          guest = invite != null;
          if (guest) {
            service.cancelNext();
            service.ytToken++;
            message("Menghubungkan ke ruang…");
          } else {
            publish.run();
            ready.accept(connection.invite());
          }
          service.signal();
        });
        try (RoomLink room = connection) {
          if (invite == null) room.serve();
          else {
            int failures = 0;
            while (session == generation) {
              long start = SystemClock.elapsedRealtime();
              try {
                JSONObject data = new JSONObject(room.poll());
                long delay = (SystemClock.elapsedRealtime() - start) / 2;
                service.handler.post(() -> {
                  if (session == generation) follow(data, delay);
                });
                failures = 0;
              } catch (Exception e) {
                if (++failures >= 5) throw e;
              }
              Thread.sleep(450);
            }
          }
        }
      } catch (Exception e) {
        service.handler.post(() -> {
          if (session != generation) return;
          boolean stop = guest && !target.isEmpty();
          leave();
          if (stop) service.pause();
          message("Ruang tidak terhubung. Periksa kode dan Wi-Fi yang sama.");
        });
      }
    }, "BluesicRoom").start();
  }

  private final Runnable publish = new Runnable() {
    public void run() {
      if (!active() || guest) return;
      JSONObject s = service.song;
      if (s == null || Math.abs(service.speed - 1f) > .001f) {
        leave();
        message("Ruang berakhir. Gunakan kecepatan normal.");
        return;
      }
      link.snapshot = Core.obj("title", s.optString("title"), "artist", s.optString("artist"),
          "ms", service.length(), "position", service.position(),
          "playing", service.playing && !service.buffering).toString();
      service.handler.postDelayed(this, 150);
    }
  };

  private void follow(JSONObject data, long delay) {
    if (Math.abs(service.speed - 1f) > .001f) {
      leave();
      message("Keluar dari ruang karena kecepatan berubah.");
      return;
    }
    String key = data.optString("title") + "\n" + data.optString("artist");
    boolean play = data.optBoolean("playing");
    int position = Math.max(0, data.optInt("position")) + (play ? (int)delay : 0);
    if (!key.equals(previous) || (target.isEmpty() && ++missed >= 12)) {
      boolean changed = !key.equals(previous);
      missed = 0;
      previous = key;
      JSONArray ids = Core.run("matchLocal", "items", new JSONArray().put(data)).optJSONArray("ids");
      target = ids == null ? "" : ids.optString(0, "");
      if (target.isEmpty()) {
        if (service.playing || service.pending) service.hold(true);
        if (changed) message("Belum ada di HP: " + data.optString("title"));
        return;
      }
      if (!target.equals(Core.id(service.song))) {
        JSONObject track = Core.change("play", "src", "everything", "id", target)
            .optJSONObject("play");
        if (track == null || !target.equals(Core.id(track))) { target = ""; return; }
        service.startAt(track, play ? System.currentTimeMillis() - position : 0);
        if (!play) service.pending = false;
      }
      wasPlaying = !play;
      lastSeek = 0;
    }
    if (target.isEmpty() || !target.equals(Core.id(service.song))) return;
    if (!service.ready) {
      service.pending = play;
      service.anchor = play ? System.currentTimeMillis() - position : 0;
      return;
    }
    boolean transition = play != wasPlaying;
    if (!play && service.playing) service.hold(true);
    long drift = Math.abs((long)service.position() - position);
    long now = SystemClock.elapsedRealtime();
    if (drift > (transition || !play ? 130 : 650) && (transition || now - lastSeek > 1200)) {
      service.seek(position);
      lastSeek = now;
    }
    if (play && !service.playing && (transition || drift > 1000)) service.resume();
    wasPlaying = play;
  }

  void leave() {
    generation++;
    service.handler.removeCallbacks(publish);
    if (link != null) {
      link.close();
      if (!service.playing && !service.pending) {
        service.handler.removeCallbacks(service.shutdown);
        service.handler.postDelayed(service.shutdown, 180000);
      }
    }
    link = null;
    guest = false;
    previous = target = "";
    service.signal();
  }
}
