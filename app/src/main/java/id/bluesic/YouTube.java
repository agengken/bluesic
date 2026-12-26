package id.bluesic;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;
import org.schabi.newpipe.extractor.*;
import org.schabi.newpipe.extractor.downloader.*;
import org.schabi.newpipe.extractor.search.SearchExtractor;
import org.schabi.newpipe.extractor.stream.*;

/** Mencari lagu di YouTube dan mengambil alamat audionya (NewPipeExtractor, GPL-3.0). */
final class YouTube {
  private static boolean ready;

  private static synchronized void init() {
    if (ready) return;
    NewPipe.init(new Http());
    ready = true;
  }

  /** Daftar lagu dari YouTube Music. */
  static JSONArray songs(String query) throws Exception {
    init();
    SearchExtractor search =
        ServiceList.YouTube.getSearchExtractor(query, Collections.singletonList("music_songs"), "");
    search.fetchPage();
    JSONArray rows = new JSONArray();
    for (InfoItem item : search.getInitialPage().getItems()) {
      if (!(item instanceof StreamInfoItem)) continue;
      StreamInfoItem s = (StreamInfoItem) item;
      List<Image> pics = s.getThumbnails();
      rows.put(
          Core.obj(
              "url", s.getUrl(),
              "id", "ytm:" + s.getUrl(),
              "title", s.getName(),
              "name", s.getName(),
              "artist", s.getUploaderName(),
              "ms", s.getDuration() * 1000,
              "cover", pics.isEmpty() ? "" : pics.get(pics.size() - 1).getUrl()));
    }
    return rows;
  }

  /** Mix YouTube dari satu lagu: rekomendasi tanpa akun. */
  static JSONArray mix(String url) throws Exception {
    init();
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("[?&]v=([\\w-]{11})").matcher(url);
    if (!m.find()) throw new IOException("Alamat lagu tidak dikenal");
    String v = m.group(1);
    JSONArray rows = new JSONArray();
    for (StreamInfoItem s :
        org.schabi.newpipe.extractor.playlist.PlaylistInfo.getInfo(
                ServiceList.YouTube, "https://www.youtube.com/watch?v=" + v + "&list=RD" + v)
            .getRelatedItems()) {
      List<Image> pics = s.getThumbnails();
      rows.put(
          Core.obj(
              "url", s.getUrl(),
              "id", "ytm:" + s.getUrl(),
              "title", s.getName(),
              "name", s.getName(),
              "artist", s.getUploaderName(),
              "ms", s.getDuration() * 1000,
              "cover", pics.isEmpty() ? "" : pics.get(pics.size() - 1).getUrl()));
    }
    return rows;
  }

  /** Salinan lagu ditambah alamat audionya. */
  static JSONObject resolve(JSONObject song) throws Exception { return resolve(song, false); }

  static JSONObject resolve(JSONObject song, boolean saver) throws Exception {
    init();
    StreamInfo info = StreamInfo.getInfo(ServiceList.YouTube, song.getString("url"));
    AudioStream best = null;
    for (AudioStream a : info.getAudioStreams()) {
      if (!a.isUrl() || a.getDeliveryMethod() != DeliveryMethod.PROGRESSIVE_HTTP) continue;
      int rate = a.getAverageBitrate();
      int prior = best == null ? -1 : best.getAverageBitrate();
      if (best == null || PlaybackPolicy.prefer(rate, prior, saver)) best = a;
    }
    if (best == null) throw new IOException("Tidak ada audio yang bisa diputar");
    return new JSONObject(song.toString()).put("stream", best.getContent());
  }

  static JSONObject find(String title, String artist) throws Exception {
    JSONArray rows = songs(title + " " + artist);
    if (rows.length() == 0) throw new IOException("Lagu tidak ditemukan");
    return resolve(rows.getJSONObject(0));
  }

  /** Unduh audio per 1 MB; permintaan utuh sering diperlambat server. */
  static void save(JSONObject song, File to) throws Exception {
    String url = resolve(song).getString("stream");
    long at = 0, total = Long.MAX_VALUE;
    byte[] buffer = new byte[16384];
    try (OutputStream out = new FileOutputStream(to)) {
      while (at < total) {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(20000);
        c.setRequestProperty("Range", "bytes=" + at + "-" + (at + 1048575));
        if (c.getResponseCode() != 206) throw new IOException("HTTP " + c.getResponseCode());
        String range = c.getHeaderField("Content-Range");
        if (range == null) throw new IOException("Ukuran audio tidak diketahui");
        total = Long.parseLong(range.substring(range.indexOf('/') + 1));
        long before = at;
        try (InputStream in = c.getInputStream()) {
          for (int n; (n = in.read(buffer)) > 0; at += n) out.write(buffer, 0, n);
        }
        if (at == before) throw new IOException("Unduhan terputus");
      }
    }
  }

  /** Antrean khusus sampul daftar: empat unduhan sekaligus. */
  static final java.util.concurrent.ExecutorService THUMBS =
      java.util.concurrent.Executors.newFixedThreadPool(4);

  private static final android.util.LruCache<String, android.graphics.Bitmap> PICTURES =
      new android.util.LruCache<String, android.graphics.Bitmap>(16 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, android.graphics.Bitmap b) {
          return b.getByteCount();
        }
      };

  /** Sampul besar untuk pemutar. */
  static android.graphics.Bitmap picture(String url) {
    return load(url, 544);
  }

  /** Sampul kecil untuk daftar: jauh lebih ringan. */
  static android.graphics.Bitmap thumb(String url) {
    return load(url, 160);
  }

  private static android.graphics.Bitmap load(String url, int size) {
    String sized = url.replaceAll("=w\\d+-h\\d+", "=w" + size + "-h" + size);
    android.graphics.Bitmap b = PICTURES.get(sized);
    if (b != null) return b;
    try {
      HttpURLConnection c = (HttpURLConnection) new URL(sized).openConnection();
      c.setConnectTimeout(8000);
      c.setReadTimeout(8000);
      try (InputStream in = c.getInputStream()) {
        b = android.graphics.BitmapFactory.decodeStream(in);
      }
    } catch (Exception e) {
      return null;
    }
    if (b != null) PICTURES.put(sized, b);
    return b;
  }

  private static final class Http extends Downloader {
    @Override
    public Response execute(Request request) throws IOException {
      HttpURLConnection c = (HttpURLConnection) new URL(request.url()).openConnection();
      c.setConnectTimeout(20000);
      c.setReadTimeout(20000);
      c.setRequestMethod(request.httpMethod());
      c.setRequestProperty(
          "User-Agent", "Mozilla/5.0 (Windows NT 10.0; rv:128.0) Gecko/20100101 Firefox/128.0");
      for (Map.Entry<String, List<String>> h : request.headers().entrySet())
        for (String v : h.getValue()) c.addRequestProperty(h.getKey(), v);
      byte[] body = request.dataToSend();
      if (body != null) {
        c.setDoOutput(true);
        try (OutputStream out = c.getOutputStream()) {
          out.write(body);
        }
      }
      int code = c.getResponseCode();
      String text = "";
      try (InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream()) {
        if (in != null) {
          ByteArrayOutputStream all = new ByteArrayOutputStream();
          byte[] buffer = new byte[8192];
          for (int n; (n = in.read(buffer)) > 0; ) all.write(buffer, 0, n);
          text = new String(all.toByteArray(), StandardCharsets.UTF_8);
        }
      }
      return new Response(
          code, c.getResponseMessage(), c.getHeaderFields(), text, c.getURL().toString());
    }
  }
}
