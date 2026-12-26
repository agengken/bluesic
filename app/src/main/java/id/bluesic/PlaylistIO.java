package id.bluesic;

import android.net.Uri;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

final class PlaylistIO {
  static String metadata(String input) {
    try {
      Uri u = Uri.parse(input.trim());
      if (!"https".equals(u.getScheme()) || u.getUserInfo() != null || u.getPort() != -1)
        return null;
      List<String> parts = u.getPathSegments();
      if (parts.size() < 2) return null;
      if ("open.spotify.com".equalsIgnoreCase(u.getHost())) {
        String kind = parts.get(parts.size() - 2), id = parts.get(parts.size() - 1);
        if ((kind.equals("playlist") || kind.equals("album")) && id.matches("[0-9A-Za-z]{22}"))
          return "https://open.spotify.com/embed/" + kind + "/" + id;
      }
      if ("music.apple.com".equalsIgnoreCase(u.getHost()) && parts.size() >= 3) {
        String region = parts.get(0), type = parts.get(1), id = parts.get(parts.size() - 1);
        if (!region.matches("[a-zA-Z]{2}")
            || !type.matches("playlist|album")
            || !id.matches("(pl\\.[a-zA-Z0-9.\\-]+|[0-9]+)")) return null;
        Uri.Builder base = new Uri.Builder().scheme("https").authority("music.apple.com");
        for (String part : parts) base.appendPath(part);
        return base.build().toString();
      }
    } catch (Exception ignored) {
    }
    return null;
  }

  static String cell(String s) {
    s = s.replace('\n', ' ').replace('\r', ' ').trim();
    if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) != -1) s = "'" + s;
    return "\"" + s.replace("\"", "\"\"") + "\"";
  }

  static String csv(String src, String name) {
    StringBuilder csv = new StringBuilder("Title,Artist\r\n");
    int at = 0;
    do {
      JSONObject batch = Core.run("browse", "src", src, "name", name, "offset", at, "limit", 150);
      JSONArray items = batch.optJSONArray("items");
      if (items == null || items.length() == 0) break;
      for (int i = 0; i < items.length(); i++) {
        JSONObject t = items.optJSONObject(i);
        csv.append(cell(t.optString("title")))
            .append(',')
            .append(cell(t.optString("artist")))
            .append("\r\n");
      }
      at += items.length();
      if (at >= batch.optInt("total")) break;
    } while (at < 5000);
    return csv.toString();
  }

  static String invite(JSONObject song, long position) {
    JSONObject stub =
        Core.obj(
            "title",
            song.optString("title"),
            "artist",
            song.optString("artist"),
            "anchor",
            System.currentTimeMillis() - position);
    return "BLU3-"
        + Base64.encodeToString(
            stub.toString().getBytes(StandardCharsets.UTF_8),
            Base64.NO_WRAP | Base64.URL_SAFE | Base64.NO_PADDING);
  }

  static JSONObject readInvite(String text) throws Exception {
    int start = text.indexOf("BLU3-");
    if (start < 0 || text.length() > 4096) throw new IllegalArgumentException();
    String data = text.substring(start + 5).split("\\s+", 2)[0];
    return new JSONObject(
        new String(
            Base64.decode(data, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING),
            StandardCharsets.UTF_8));
  }
}
