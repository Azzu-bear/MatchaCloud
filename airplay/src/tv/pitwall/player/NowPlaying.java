package tv.pitwall.player;

import android.graphics.Bitmap;
import android.os.SystemClock;

/** What is playing, shared between the receiver and the screen. All fields guarded by the class. */
final class NowPlaying {
  static String title = "", artist = "", album = "", sender = "";
  static Bitmap artwork;
  static boolean connected, playing;
  /** Track position from the phone, in RTP samples, and when it arrived. */
  static long start, current, end, progressAt;
  /** AirPlay volume, -30..0 dB, or -144 for mute. */
  static float volume = -10f;
  static int version; // bumps on every change so the screen knows to redraw

  static synchronized void clear() {
    title = artist = album = "";
    artwork = null;
    start = current = end = 0;
    playing = false;
    version++;
  }

  static synchronized void setText(String t, String ar, String al) {
    if (t != null) title = t;
    if (ar != null) artist = ar;
    if (al != null) album = al;
    version++;
  }

  static synchronized void setArtwork(Bitmap b) { artwork = b; version++; }

  static synchronized void setProgress(long s, long c, long e) {
    start = s; current = c; end = e;
    progressAt = SystemClock.elapsedRealtime();
    version++;
  }

  static synchronized void setPlaying(boolean p) {
    if (p && !playing) progressAt = SystemClock.elapsedRealtime();
    if (!p && playing) {
      // freeze the position where it paused
      current += (SystemClock.elapsedRealtime() - progressAt) * 44100L / 1000L;
      progressAt = SystemClock.elapsedRealtime();
    }
    playing = p;
    version++;
  }

  /** True while the phone has hung up after pausing: the song stays on screen until it comes back. */
  static boolean away;
  static long awaySince;

  static synchronized void setConnected(boolean c, String who) {
    if (!c && !title.isEmpty()) {
      // iPhones end the AirPlay session when you pause and start a new one when you press play
      setPlaying(false);
      away = true;
      awaySince = SystemClock.elapsedRealtime();
      version++;
      return;
    }
    connected = c;
    away = false;
    if (c) sender = who == null ? "" : who;
    if (!c) playing = false;
    version++;
  }

  static synchronized void setVolume(float v) { volume = v; version++; }

  /**
   * Seconds into the song of what the TV is sounding right now, for lyrics: taken from the samples
   * actually leaving the speaker when audio is flowing, otherwise from the phone's progress.
   */
  static double lyricsPosition() {
    AudioOut a = AudioOut.active;
    long audible = a == null ? -1 : a.audibleRtp();
    long s;
    synchronized (NowPlaying.class) { s = start; }
    if (audible >= 0 && s != 0) {
      long d = (audible - s) & 0xffffffffL; // RTP time wraps at 2^32
      if (d < 44100L * 3600) return d / 44100.0;
    }
    return position()[0];
  }

  /** Elapsed and total seconds, moving on with the clock while playing. */
  static synchronized double[] position() {
    if (end <= start) return new double[] {0, 0};
    long cur = current;
    if (playing) cur += (SystemClock.elapsedRealtime() - progressAt) * 44100L / 1000L;
    double total = (end - start) / 44100.0;
    double el = Math.max(0, Math.min(total, (cur - start) / 44100.0));
    return new double[] {el, total};
  }
}
