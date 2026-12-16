package tv.pitwall.player;

import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Time-synced lyrics for the song that is playing, looked up on LRCLIB (lrclib.net, free, no account).
 * Only the song title, artist, album and length are sent.
 */
final class Lyrics {
  private static final String TAG = "PitWallLyrics";

  enum State { IDLE, LOADING, SYNCED, PLAIN, INSTRUMENTAL, NONE }

  /** One sung line: when it starts, its text, and word start times if the lyrics have them. */
  static final class Line {
    final double t;
    final String text;
    final double[] wordT;    // start time of each word, or null
    final int[] wordAt;      // character index where each word starts
    Line(double t, String text, double[] wordT, int[] wordAt) {
      this.t = t; this.text = text; this.wordT = wordT; this.wordAt = wordAt;
    }
  }

  static volatile State state = State.IDLE;
  static volatile List<Line> lines = Collections.emptyList();
  static volatile String plain = "";
  private static volatile String key = "";

  /** Looks the song up once per title/artist; safe to call on every frame. */
  static void request(String title, String artist, String album) {
    if (title == null || title.isEmpty()) return;
    String k = title + "\u0001" + artist;
    if (k.equals(key)) return;
    key = k;
    state = State.LOADING;
    lines = Collections.emptyList();
    plain = "";
    new Thread(() -> fetch(k, title, artist, album), "PitWallLyrics").start();
  }

  static void reset() {
    key = "";
    state = State.IDLE;
    lines = Collections.emptyList();
    plain = "";
  }

  private static void fetch(String k, String title, String artist, String album) {
    try {
      Thread.sleep(500); // the track length usually arrives just after the title
      double dur = NowPlaying.position()[1];
      JSONObject best = search(title, artist, dur);
      if (best == null) {
        // retry without "(feat. …)", "- Remastered 2011" and a second artist
        String t2 = title.replaceAll("\\s*[\\(\\[][^\\)\\]]*[\\)\\]]", "").replaceAll("\\s+-\\s+.*$", "").trim();
        String a2 = artist.split("\\s*(,|&| feat\\.? | ft\\.? | x )\\s*")[0].trim();
        if (!t2.equals(title) || !a2.equals(artist)) best = search(t2, a2, dur);
      }
      if (!k.equals(key)) return; // the song changed while we were looking
      if (best == null) { state = State.NONE; Log.i(TAG, "no lyrics for " + title); return; }
      if (best.optBoolean("instrumental")) { state = State.INSTRUMENTAL; return; }
      String synced = best.optString("syncedLyrics", "");
      if (!synced.isEmpty() && !"null".equals(synced)) {
        List<Line> parsed = parse(synced);
        if (!parsed.isEmpty()) {
          lines = parsed;
          state = State.SYNCED;
          Log.i(TAG, "synced lyrics: " + parsed.size() + " lines for " + title);
          return;
        }
      }
      String pl = best.optString("plainLyrics", "");
      if (!pl.isEmpty() && !"null".equals(pl)) { plain = pl; state = State.PLAIN; return; }
      state = State.NONE;
    } catch (Exception e) {
      Log.w(TAG, "lookup failed: " + e);
      if (k.equals(key)) state = State.NONE;
    }
  }

  /** Best match from LRCLIB's search: synced lyrics first, then the closest length. */
  private static JSONObject search(String title, String artist, double dur) throws Exception {
    String q = "https://lrclib.net/api/search?track_name=" + URLEncoder.encode(title, "UTF-8")
        + (artist.isEmpty() ? "" : "&artist_name=" + URLEncoder.encode(artist, "UTF-8"));
    JSONArray arr = new JSONArray(get(q));
    JSONObject best = null;
    double bestScore = Double.MAX_VALUE;
    for (int i = 0; i < arr.length(); i++) {
      JSONObject o = arr.getJSONObject(i);
      boolean synced = o.optString("syncedLyrics", "").length() > 10;
      boolean any = synced || o.optString("plainLyrics", "").length() > 10 || o.optBoolean("instrumental");
      if (!any) continue;
      double d = o.optDouble("duration", 0);
      double off = dur > 0 && d > 0 ? Math.abs(d - dur) : 5;
      if (dur > 0 && d > 0 && off > 15) continue; // a different version of the song
      double score = off + (synced ? 0 : 1000);
      if (score < bestScore) { bestScore = score; best = o; }
    }
    return best;
  }

  private static String get(String url) throws Exception {
    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
    c.setConnectTimeout(6000);
    c.setReadTimeout(8000);
    c.setRequestProperty("User-Agent", "MatchaCloud/1.0 (Fire TV AirPlay receiver)");
    try (InputStream in = c.getInputStream()) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] b = new byte[8192];
      for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
      return out.toString("UTF-8");
    } finally {
      c.disconnect();
    }
  }

  private static final Pattern TAG_T = Pattern.compile("\\[(\\d+):(\\d+(?:[.:]\\d+)?)\\]");
  private static final Pattern WORD_T = Pattern.compile("<(\\d+):(\\d+(?:[.:]\\d+)?)>");

  private static double secs(String m, String s) {
    return Integer.parseInt(m) * 60 + Double.parseDouble(s.replace(':', '.'));
  }

  /** LRC, including lines with several time tags and "enhanced" per-word <mm:ss.xx> tags. */
  static List<Line> parse(String lrc) {
    List<Line> out = new ArrayList<>();
    for (String raw : lrc.split("\r?\n")) {
      Matcher m = TAG_T.matcher(raw);
      List<Double> times = new ArrayList<>();
      int end = 0;
      while (m.find() && m.start() == end) {
        times.add(secs(m.group(1), m.group(2)));
        end = m.end();
      }
      if (times.isEmpty()) continue;
      String body = raw.substring(end);
      // word timings
      List<Double> wt = new ArrayList<>();
      List<Integer> wa = new ArrayList<>();
      StringBuilder text = new StringBuilder();
      Matcher w = WORD_T.matcher(body);
      int last = 0;
      while (w.find()) {
        text.append(body, last, w.start());
        wt.add(secs(w.group(1), w.group(2)));
        int at = text.length();
        while (at < text.length() && text.charAt(at) == ' ') at++;
        wa.add(at);
        last = w.end();
      }
      text.append(body.substring(last));
      String s = text.toString().trim();
      int lead = text.length() - text.toString().replaceAll("^\\s+", "").length();
      double[] wordT = null;
      int[] wordAt = null;
      if (wt.size() > 1) {
        wordT = new double[wt.size()];
        wordAt = new int[wt.size()];
        for (int i = 0; i < wt.size(); i++) {
          wordT[i] = wt.get(i);
          wordAt[i] = Math.max(0, Math.min(s.length(), wa.get(i) - lead));
        }
      }
      for (double t : times) out.add(new Line(t, s, wordT, wordAt));
    }
    Collections.sort(out, (a, b) -> Double.compare(a.t, b.t));
    return out;
  }
}
