package id.bluesic;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Rank metadata conservatively. Never apply another recording's timing to a cover. */
final class LyricSearch {
  private static final Pattern TIME = Pattern.compile("(?m)^\\s*\\[\\d{1,3}:[0-5]?\\d(?:\\.\\d+)?\\]");
  private static final Pattern VERSION = Pattern.compile("\\b(live|remix|cover|acoustic|akustik|sped up|slowed)\\b");

  static String clean(String s) {
    return Normalizer.normalize(s, Normalizer.Form.NFD).toLowerCase(Locale.ROOT)
        .replaceAll("\\p{M}+", "").replaceAll("[^\\p{L}\\p{N}]+"," ").trim();
  }

  static String artist(String s) {
    String a = clean(s).replaceFirst(" (topic|official|vevo)$", "");
    return a.matches("artis tak dikenal|unknown( artist)?") ? "" : a;
  }

  private static String title(String s, String a) {
    String t = clean(s).replaceAll("\\b(official (music |lyric |lyrics )?(video|audio)|official|music video|lyric video|video lirik|lyrics?|lirik|hd|4k)\\b"," ")
        .replaceAll(" +"," ").trim();
    if (!a.isEmpty() && t.startsWith(a + " ")) t = t.substring(a.length()+1);
    if (!a.isEmpty() && t.endsWith(" " + a)) t = t.substring(0,t.length()-a.length()-1);
    return t.trim();
  }

  private static String base(String s) {
    String t = VERSION.matcher(s).replaceAll(" ").replaceAll(" +"," ").trim();
    return t.isEmpty() ? s : t;
  }

  private static String variants(String s) {
    Matcher m = VERSION.matcher(s);
    StringBuilder result = new StringBuilder();
    while (m.find()) result.append(m.group()).append(' ');
    return result.toString();
  }

  // Allow a single misspelling in longer names, never a different short title.
  private static boolean near(String a, String b) {
    if (a.equals(b)) return true;
    if (Math.min(a.length(), b.length()) < 7 || Math.abs(a.length()-b.length()) > 1) return false;
    int i=0;
    while (i<a.length() && i<b.length() && a.charAt(i)==b.charAt(i)) i++;
    return a.substring(i+(a.length()>=b.length()?1:0))
        .equals(b.substring(i+(b.length()>=a.length()?1:0)));
  }

  static boolean valid(String text) {
    return text != null && text.length() <= 160000 && !text.trim().isEmpty()
        && text.indexOf('\0') < 0 && text.indexOf('\ufffd') < 0 && !text.trim().equalsIgnoreCase("null");
  }

  final String name, singer;
  final double seconds;
  private String timed = "", plain = "";
  private double timeScore = Double.MAX_VALUE, plainScore = Double.MAX_VALUE;

  LyricSearch(JSONObject song) {
    singer = artist(song.optString("artist"));
    name = title(song.optString("title"), singer);
    seconds = song.optLong("ms") / 1000.0;
  }

  Set<String> queries() {
    Set<String> q = new LinkedHashSet<>();
    if (name.isEmpty() || name.equals("tanpa judul")) return q;
    q.add((name+" "+singer).trim());
    q.add((base(name)+" "+singer).trim());
    q.add(base(name));
    return q;
  }

  void consider(JSONArray versions) {
    for (int i=0; i<versions.length(); i++) {
      JSONObject v = versions.optJSONObject(i);
      if (v==null || v.optBoolean("instrumental")) continue;
      String a = artist(v.optString("artistName"));
      String t = title(v.optString("trackName"), a);
      if (t.isEmpty() || a.isEmpty() || !near(base(name),base(t))) continue;
      double length = v.optDouble("duration",0);
      boolean known = seconds>0 && length>0;
      double delta = known ? Math.abs(length-seconds) : 0;
      boolean exact = name.equals(t);
      if (singer.isEmpty()) {
        if (!known || delta>1 || !exact || name.length()<8) continue;
      } else if (!near(singer,a) || (!singer.equals(a) && (!exact || !known || delta>2))) continue;
      if (!base(name).equals(base(t)) && (!known || delta>2)) continue;
      if (delta>Math.min(30,Math.max(10,seconds*.12))) continue;
      double score = delta + (exact?0:4) + (singer.equals(a)?0:3) + (known?0:6);
      String sync = v.isNull("syncedLyrics") ? "" : v.optString("syncedLyrics");
      String text = v.isNull("plainLyrics") ? "" : v.optString("plainLyrics");
      boolean hasTime = valid(sync) && TIME.matcher(sync).find();
      if (hasTime && delta<=5 && variants(name).equals(variants(t)) && score<timeScore) {
        timed=sync;
        timeScore=score;
      }
      if (!valid(text) && valid(sync)) text=sync.replaceAll("(?m)^\\s*(?:\\[[^\\]\\n]*\\])+","")
          .replaceAll("<\\d+:\\d+(?:\\.\\d+)?>","");
      if (valid(text) && score<plainScore) {
        plain=text;
        plainScore=score;
      }
    }
  }

  boolean hasTiming() { return !timed.isEmpty(); }
  boolean confident() { return timeScore<=1; }
  String result(String youtubeText) {
    return !timed.isEmpty() ? timed : valid(youtubeText) ? youtubeText : plain;
  }

  static String tab(JSONObject next) {
    JSONObject node=next;
    for (String key : new String[]{"contents","singleColumnMusicWatchNextResultsRenderer","tabbedRenderer","watchNextTabbedResultsRenderer"}) {
      node=node.optJSONObject(key);
      if (node==null) return "";
    }
    JSONArray tabs=node.optJSONArray("tabs");
    for (int i=0; tabs!=null && i<tabs.length(); i++) {
      JSONObject item=tabs.optJSONObject(i);
      JSONObject tab=item==null?null:item.optJSONObject("tabRenderer");
      JSONObject endpoint=tab==null?null:tab.optJSONObject("endpoint");
      JSONObject browse=endpoint==null?null:endpoint.optJSONObject("browseEndpoint");
      if (browse==null || tab.optBoolean("unselectable")) continue;
      String id=browse.optString("browseId");
      if (id.startsWith("MPLY") || tab.optString("title").matches("(?i)lyrics|lirik")) return id;
    }
    return "";
  }

  static String description(JSONObject page) {
    JSONObject contents=page.optJSONObject("contents");
    JSONObject section=contents==null?null:contents.optJSONObject("sectionListRenderer");
    JSONArray items=section==null?null:section.optJSONArray("contents");
    for (int i=0; items!=null && i<items.length(); i++) {
      JSONObject item=items.optJSONObject(i);
      JSONObject shelf=item==null?null:item.optJSONObject("musicDescriptionShelfRenderer");
      JSONObject desc=shelf==null?null:shelf.optJSONObject("description");
      if (desc==null) continue;
      JSONArray runs=desc.optJSONArray("runs");
      StringBuilder text=new StringBuilder(desc.optString("simpleText"));
      for (int k=0; runs!=null && k<runs.length(); k++)
        if (runs.optJSONObject(k)!=null) text.append(runs.optJSONObject(k).optString("text"));
      if (valid(text.toString())) return text.toString().trim();
    }
    return "";
  }
}
