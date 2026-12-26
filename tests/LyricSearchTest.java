package id.bluesic;

import org.json.*;

public class LyricSearchTest {
  static JSONObject row(String name, String artist, int duration) throws Exception {
    return new JSONObject().put("trackName",name).put("artistName",artist)
        .put("duration",duration).put("syncedLyrics","[00:01.20]TEST").put("plainLyrics","TEXT");
  }
  static LyricSearch search(String title) throws Exception {
    return new LyricSearch(new JSONObject().put("title",title)
        .put("artist","Studio Uji - Topic").put("ms",200000));
  }
  static void expect(String expected, String actual) {
    if (!expected.equals(actual)) throw new AssertionError(expected+" != "+actual);
  }
  public static void main(String[] args) throws Exception {
    LyricSearch s=search("Studio Uji - Simulasi (Official Music Video)");
    expect("simulasi studio uji",s.queries().iterator().next());
    expect("YOUTUBE",s.result("YOUTUBE"));
    s.consider(new JSONArray().put(row("Simulasi","Artis Lain",200))
        .put(row("Simulasi","Studio Uji",300)).put(row("Berbeda","Studio Uji",200)));
    expect("",s.result(""));
    s.consider(new JSONArray().put(row("Simulasi","Studio Uji",208)));
    expect("TEXT",s.result(""));
    expect("YOUTUBE",s.result("YOUTUBE"));
    s.consider(new JSONArray().put(row("Simulasi","Studio Uji",202))
        .put(row("Simulasi","Studio Uji",200).put("syncedLyrics","[00:01]MATCH")));
    expect("[00:01]MATCH",s.result("YOUTUBE"));
    s=search("Simulasi (Live)");
    s.consider(new JSONArray().put(row("Simulasi","Studio Uji",200)));
    expect("TEXT",s.result(""));
    s=search("Simulasi");
    s.consider(new JSONArray().put(row("Simulasii","Studio Uji",201)));
    expect("[00:01.20]TEST",s.result(""));
    s=search("Simulasi");
    s.consider(new JSONArray().put(row("Simulasi","Studio Uji",200).put("syncedLyrics",JSONObject.NULL)));
    expect("TEXT",s.result(""));
    JSONObject tab=new JSONObject("{tabRenderer:{title:'Lirik',endpoint:{browseEndpoint:{browseId:'MPLY123'}}}}");
    JSONObject page=new JSONObject().put("tabs",new JSONArray().put(tab));
    for (String name:new String[]{"watchNextTabbedResultsRenderer","tabbedRenderer","singleColumnMusicWatchNextResultsRenderer","contents"})
      page=new JSONObject().put(name,page);
    expect("MPLY123", LyricSearch.tab(page));
    expect("",LyricSearch.tab(new JSONObject()));
    expect("AB",LyricSearch.description(new JSONObject("{contents:{sectionListRenderer:{contents:[{musicDescriptionShelfRenderer:{description:{runs:[{text:'A'},{text:'B'}]}}}]}}}")));
    System.out.println("Metadata, ranking, timing, fallback and YouTube tab parsing OK");
  }
}
