package id.bluesic;

final class ArtworkSize {
  private static final java.util.regex.Pattern SIZE =
      java.util.regex.Pattern.compile("=w([0-9]{1,5})-h([0-9]{1,5})(?![0-9])");
  static String url(String source,int edge) {
    java.util.regex.Matcher m = SIZE.matcher(source);
    if (edge <= 0 || !m.find()) return source;
    int w=Integer.parseInt(m.group(1)), h=Integer.parseInt(m.group(2));
    if (w==0 || h==0) return source;
    float scale=edge/(float)Math.max(w,h);
    return m.replaceFirst("=w"+Math.max(1,Math.round(w*scale))+"-h"+Math.max(1,Math.round(h*scale)));
  }
}
