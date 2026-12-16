package tv.pitwall.player;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.SystemClock;
import android.util.Log;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Plays 44.1 kHz stereo audio packets through the TV, keeping the music going through Wi-Fi trouble.
 *
 * Packets are held in a jitter buffer keyed by their RTP sequence number and played strictly in
 * order from about a second of reserve. A missing packet is asked for again (through the
 * {@link Resender}); if it still has not come by the time it is due, 8 ms of silence takes its place
 * so the timing and the reserve hold. The reserve is kept steady by adding or dropping a single
 * sample now and then, which absorbs the small clock difference between the phone and the TV.
 */
final class AudioOut {
  private static final String TAG = "PitWallAudio";
  private static final int RATE = 44100;
  /** Reserve to build before playing, and to hold while playing. */
  private static final int TARGET_MS = 1000;
  /** After a real outage, start again sooner rather than wait for the full reserve. */
  private static final int RESTART_MS = 300;
  /** How long to wait after a request before asking again, and how many times to ask. */
  private static final int RESEND_AGAIN_MS = 250, RESEND_TRIES = 3;

  /** Asks the phone to send packets again: first sequence number and how many. */
  interface Resender { void resend(int seq, int count); }

  private static final class Packet {
    final long rtp;
    final short[] pcm;
    Packet(long rtp, short[] pcm) { this.rtp = rtp; this.pcm = pcm; }
  }

  /** The receiver playing right now, so the screen can ask what is audible. */
  static volatile AudioOut active;

  private final Object lock = new Object();
  private final HashMap<Integer, Packet> buffer = new HashMap<>();
  /** Missing sequence numbers -> {when last asked, times asked}. */
  private final HashMap<Integer, long[]> missing = new HashMap<>();
  private Resender resender;
  private int nextSeq = -1;     // next packet to play
  private int highSeq = -1;     // newest packet received
  private int frames = 352;     // samples per packet, learned from the stream
  private boolean filling = true;
  private int fillMs = TARGET_MS;

  private AudioTrack track;
  private Thread thread;
  private volatile boolean running;
  private volatile float gain = 1f;
  private volatile long endRtp = -1; // RTP time just after the last sample written
  private volatile long written;     // samples written since the last flush
  private int adjust;                // +1 add a sample per packet, -1 drop one, 0 leave alone

  // loudness of recent packets, by the sample position where each starts, for the bouncing earphones
  private static final int LEVELS = 512;
  private final float[] levelVal = new float[LEVELS];
  private final long[] levelPos = new long[LEVELS];
  private volatile int levelCount;

  // diagnostics
  private volatile int rebuffers, patched, recovered, requested, added, dropped;

  void setResender(Resender r) { synchronized (lock) { resender = r; } }

  void start() {
    synchronized (lock) {
      if (running) return;
      int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
      int size = Math.max(min * 2, RATE * 4 / 5); // about 200 ms in the TV's own buffer
      track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_STEREO,
          AudioFormat.ENCODING_PCM_16BIT, size, AudioTrack.MODE_STREAM);
      track.setStereoVolume(gain, gain);
      running = true;
      reset(TARGET_MS);
      active = this;
      thread = new Thread(this::loop, "PitWallAudio");
      thread.setPriority(Thread.MAX_PRIORITY);
      thread.start();
    }
  }

  /** Called for every audio packet, new or resent, in whatever order they arrive. */
  void put(int seq, long rtp, short[] pcm) {
    synchronized (lock) {
      if (!running) return;
      if (pcm.length / 2 > 0) frames = pcm.length / 2;
      if (nextSeq < 0) { nextSeq = seq; highSeq = seq; }
      if (before(seq, nextSeq)) return;            // too late: its slot was already played
      if (missing.remove(seq) != null) recovered++;
      buffer.put(seq, new Packet(rtp, pcm));
      if (after(seq, highSeq)) {
        // anything skipped between the newest packet and this one is missing: ask for it now
        int gap = (seq - highSeq - 1) & 0xffff;
        if (gap > 0 && gap < 500) {
          long now = SystemClock.elapsedRealtime();
          for (int i = 1; i <= gap; i++) missing.put((highSeq + i) & 0xffff, new long[] {now, 1});
          ask((highSeq + 1) & 0xffff, gap);
        }
        highSeq = seq;
      }
      lock.notifyAll();
    }
  }

  /** Pause or seek on the phone: drop everything and build the reserve again. */
  void flush() {
    synchronized (lock) {
      reset(TARGET_MS);
      if (track != null) {
        try { track.pause(); track.flush(); } catch (IllegalStateException ignored) { }
      }
      lock.notifyAll();
    }
  }

  private void reset(int fill) {
    buffer.clear();
    missing.clear();
    nextSeq = -1;
    highSeq = -1;
    filling = true;
    fillMs = fill;
    endRtp = -1;
    written = 0;
    adjust = 0;
    levelCount = 0;
  }

  /** AirPlay volume: -30..0, -144 is mute. */
  void setVolume(float airplay) {
    float g;
    if (airplay <= -30f) g = 0f;
    else {
      float x = (airplay + 30f) / 30f;
      g = x * x; // closer to how loudness is heard
    }
    gain = g;
    synchronized (lock) {
      if (track != null) track.setStereoVolume(g, g);
    }
  }

  void stop() {
    Thread t;
    synchronized (lock) {
      running = false;
      if (active == this) active = null;
      t = thread;
      thread = null;
      lock.notifyAll();
    }
    if (t != null) {
      t.interrupt();
      try { t.join(1000); } catch (InterruptedException ignored) { }
    }
    synchronized (lock) {
      if (track != null) {
        try { track.stop(); } catch (IllegalStateException ignored) { }
        track.release();
        track = null;
      }
      reset(TARGET_MS);
    }
  }

  /** RTP time of the sample coming out of the TV now, or -1 if nothing is playing. */
  long audibleRtp() {
    AudioTrack t;
    synchronized (lock) { t = track; if (filling) return -1; }
    long end = endRtp;
    if (t == null || end < 0) return -1;
    long head;
    try { head = t.getPlaybackHeadPosition() & 0xffffffffL; } catch (IllegalStateException e) { return -1; }
    return end - Math.max(0, written - head);
  }

  /** Loudness (0..1) of the audio coming out of the TV right now; 0 when nothing is playing. */
  float levelNow() {
    AudioTrack t;
    synchronized (lock) { t = track; if (filling) return 0; }
    if (t == null) return 0;
    long head;
    try { head = t.getPlaybackHeadPosition() & 0xffffffffL; } catch (IllegalStateException e) { return 0; }
    int n = levelCount;
    // newest packet that has started playing
    for (int k = 1; k <= Math.min(n, LEVELS); k++) {
      int i = (n - k) % LEVELS;
      if (levelPos[i] <= head) return levelVal[i];
    }
    return 0;
  }

  private static float rms(short[] pcm) {
    if (pcm.length == 0) return 0;
    double sum = 0;
    for (int i = 0; i < pcm.length; i += 2) { double v = pcm[i] + pcm[i + 1]; sum += v * v; }
    return (float) Math.min(1.0, Math.sqrt(sum / (pcm.length / 2)) / 65536.0 * 2.5);
  }

  /** Buffer state for the logs. */
  String stats() {
    AudioTrack t;
    int reserve;
    synchronized (lock) { t = track; reserve = reserveMs(); }
    int under = -1;
    if (t != null && android.os.Build.VERSION.SDK_INT >= 24) {
      try { under = t.getUnderrunCount(); } catch (IllegalStateException ignored) { }
    }
    return "reserve=" + reserve + "ms resendAsked=" + requested + " recovered=" + recovered + " patched=" + patched
        + " drift+" + added + "/-" + dropped + " rebuffers=" + rebuffers + " underruns=" + under;
  }

  // ------------------------------------------------------------------ playback

  private void loop() {
    try {
      while (running) {
        short[] out;
        long rtp;
        synchronized (lock) {
          if (filling) {
            // build the reserve, or stop waiting after 2 s and start with what there is
            long until = SystemClock.elapsedRealtime() + 2000;
            while (running && filling && (nextSeq < 0 || reserveMs() < fillMs)) {
              if (nextSeq >= 0 && SystemClock.elapsedRealtime() > until) break;
              retryMissing();
              lock.wait(20);
            }
            if (!running) break;
            if (nextSeq < 0) continue;
            filling = false;
            if (track != null) track.play();
          }
          retryMissing();
          Packet pk = buffer.remove(nextSeq);
          if (pk == null && buffer.isEmpty()) {
            // nothing at all is arriving: the phone paused or the Wi-Fi dropped out
            if (!waitForAny(1500)) {
              rebuffers++;
              filling = true;
              fillMs = RESTART_MS;
              nextSeq = -1;
              continue;
            }
            pk = buffer.remove(nextSeq);
          }
          if (pk == null) {
            // later packets are here but this one never came: keep time with silence
            patched++;
            missing.remove(nextSeq);
            out = new short[frames * 2];
            rtp = endRtp >= 0 ? endRtp : -1;
          } else {
            out = pk.pcm;
            rtp = pk.rtp;
          }
          nextSeq = (nextSeq + 1) & 0xffff;
          out = holdReserve(out);
        }
        AudioTrack t;
        synchronized (lock) { t = track; }
        if (t == null) continue;
        int idx = levelCount % LEVELS;
        levelPos[idx] = written;
        levelVal[idx] = rms(out);
        levelCount++;
        t.write(out, 0, out.length); // blocks while the TV's own buffer is full: this paces playback
        written += out.length / 2;
        if (rtp >= 0) endRtp = rtp + frames;
      }
    } catch (InterruptedException ignored) {
    } catch (Exception e) {
      Log.e(TAG, "audio loop", e);
    }
  }

  /** Waits up to ms for any packet; true if one came. Called holding the lock. */
  private boolean waitForAny(long ms) throws InterruptedException {
    long until = SystemClock.elapsedRealtime() + ms;
    while (running && buffer.isEmpty()) {
      long left = until - SystemClock.elapsedRealtime();
      if (left <= 0) return false;
      lock.wait(Math.min(left, 20));
    }
    return !buffer.isEmpty();
  }

  /** Milliseconds of audio waiting in the jitter buffer. Called holding the lock. */
  private int reserveMs() {
    if (nextSeq < 0) return 0;
    int span = ((highSeq - nextSeq) & 0xffff) + 1;
    if (span > 0x8000) return 0;
    return (int) (span * (long) frames * 1000 / RATE);
  }

  /**
   * Keeps the reserve near TARGET_MS: when it runs high, drop one sample from this packet; when it
   * runs low, repeat one. One sample in 352 is far too small to hear. Called holding the lock.
   */
  private short[] holdReserve(short[] pcm) {
    int r = reserveMs();
    if (r > TARGET_MS + 250) adjust = -1;
    else if (r < TARGET_MS - 250) adjust = 1;
    else if (Math.abs(r - TARGET_MS) < 60) adjust = 0;
    int n = pcm.length / 2;
    if (adjust < 0 && n > 2) {
      dropped++;
      short[] o = new short[(n - 1) * 2];
      int cut = n / 2; // drop a sample from the middle
      System.arraycopy(pcm, 0, o, 0, cut * 2);
      System.arraycopy(pcm, (cut + 1) * 2, o, cut * 2, (n - cut - 1) * 2);
      return o;
    }
    if (adjust > 0 && n > 2) {
      added++;
      short[] o = new short[(n + 1) * 2];
      int cut = n / 2; // repeat a sample in the middle
      System.arraycopy(pcm, 0, o, 0, (cut + 1) * 2);
      System.arraycopy(pcm, cut * 2, o, (cut + 1) * 2, (n - cut) * 2);
      return o;
    }
    return pcm;
  }

  /** Asks again for packets still missing a while after the last request. Called holding the lock. */
  private void retryMissing() {
    if (missing.isEmpty()) return;
    long now = SystemClock.elapsedRealtime();
    Iterator<Map.Entry<Integer, long[]>> it = missing.entrySet().iterator();
    while (it.hasNext()) {
      Map.Entry<Integer, long[]> e = it.next();
      int seq = e.getKey();
      long[] st = e.getValue();
      if (nextSeq >= 0 && before(seq, nextSeq)) { it.remove(); continue; }
      if (now - st[0] >= RESEND_AGAIN_MS && st[1] < RESEND_TRIES) {
        st[0] = now;
        st[1]++;
        ask(seq, 1);
      }
    }
  }

  private void ask(int seq, int count) {
    Resender r = resender;
    if (r == null) return;
    requested += count;
    r.resend(seq, count);
  }

  /** 16-bit sequence comparisons that survive wrapping from 65535 to 0. */
  private static boolean before(int a, int b) { int d = (b - a) & 0xffff; return d != 0 && d < 0x8000; }
  private static boolean after(int a, int b) { return before(b, a); }
}
