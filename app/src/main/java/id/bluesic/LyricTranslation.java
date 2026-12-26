package id.bluesic;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.*;
import org.json.JSONArray;

/** Keep line boundaries intact so timestamps and word offsets always belong to the original. */
final class LyricTranslation {
  interface Request { String translate(String text) throws Exception; }

  static String request(String text, String lang) throws Exception {
    String url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl="
        + lang + "&dt=t&q=" + URLEncoder.encode(text, "UTF-8");
    JSONArray parts = new JSONArray(MediaFiles.text(url, 96000)).getJSONArray(0);
    StringBuilder result = new StringBuilder();
    for (int i = 0; i < parts.length(); i++)
      result.append(parts.getJSONArray(i).optString(0, ""));
    if (result.length() == 0) throw new IOException();
    return result.toString();
  }

  static Map<String,String> translate(List<String> lines, Request remote) throws Exception {
    Map<String,String> out = new LinkedHashMap<>();
    List<String> unique = new ArrayList<>(new LinkedHashSet<>(lines));
    for (int at = 0; at < unique.size();) {
      int end = at, chars = 0;
      while (end < unique.size() && end - at < 15) {
        int length = unique.get(end).length() + 1;
        if (chars + length > 600) break;
        chars += length;
        end++;
      }
      if (end == at) throw new IOException("Baris terlalu panjang");
      List<String> group = unique.subList(at, end);
      String[] translated = remote.translate(String.join("\n", group)).trim().split("\\r?\\n");
      if (translated.length != group.size()) throw new IOException("Baris berubah");
      for (int i = 0; i < translated.length; i++) out.put(group.get(i), translated[i].trim());
      at = end;
    }
    return out;
  }
}
