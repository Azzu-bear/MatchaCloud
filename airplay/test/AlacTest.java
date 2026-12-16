import java.io.*;
import java.nio.*;
import java.nio.file.*;
import tv.pitwall.player.Alac;

// Round-trip test: decode a stereo signal that Apple's own ALAC encoder (macOS afconvert)
// compressed, packet by packet with Alac, and compare with the original samples.
// The signal is made here, the same on every machine (StrictMath, fixed random seed). The
// encoded file is committed as test/fixtures/alac-reference.caf, so the test runs anywhere.
// Usage: java -cp out AlacTest <workdir> <fixture.caf> [--regen]
//   --regen (macOS only): re-encode the fixture with afconvert, then test against it.
public class AlacTest {
  public static void main(String[] a) throws Exception {
    File dir = new File(a[0]);
    dir.mkdirs();
    File caf = new File(a[1]);
    boolean regen = a.length > 2 && a[2].equals("--regen");
    int rate = 44100, secs = 4, n = rate * secs;
    short[] pcm = new short[n * 2];
    java.util.Random rnd = new java.util.Random(7);
    for (int i = 0; i < n; i++) {
      double t = (double) i / rate;
      double env = 0.5 + 0.5 * StrictMath.sin(2 * Math.PI * 0.5 * t);
      double l = 0.45 * StrictMath.sin(2 * Math.PI * (220 + 60 * StrictMath.sin(t)) * t) * env
          + 0.2 * StrictMath.sin(2 * Math.PI * 1320 * t) + 0.05 * (rnd.nextDouble() - 0.5);
      double r = 0.4 * StrictMath.sin(2 * Math.PI * 330 * t + 1) + 0.25 * StrictMath.sin(2 * Math.PI * 97 * t)
          + 0.08 * (rnd.nextDouble() - 0.5);
      if (i > n / 2 && i < n / 2 + rate / 4) { l = 0; r = 0; } // a stretch of silence: zero runs
      if (i > 3 * n / 4 && i < 3 * n / 4 + 2000) { l = r = 0.99 * Math.signum(StrictMath.sin(t * 900)); } // loud square
      pcm[2 * i] = (short) Math.max(-32768, Math.min(32767, Math.round(l * 32767)));
      pcm[2 * i + 1] = (short) Math.max(-32768, Math.min(32767, Math.round(r * 32767)));
    }
    if (regen) {
      File wav = new File(dir, "test.wav");
      writeWav(wav, pcm, rate);
      caf.getParentFile().mkdirs();
      Process p = new ProcessBuilder("afconvert", "-f", "caff", "-d", "alac", wav.getPath(), caf.getPath())
          .inheritIO().start();
      if (p.waitFor() != 0) throw new RuntimeException("afconvert failed");
      System.out.println("re-encoded " + caf + " with afconvert");
    }
    if (!caf.isFile()) throw new FileNotFoundException(caf + " (make it on a Mac with run.sh --regen)");

    ByteBuffer bb = ByteBuffer.wrap(Files.readAllBytes(caf.toPath())).order(ByteOrder.BIG_ENDIAN);
    bb.position(8);
    byte[] cookie = null, data = null;
    long[] sizes = null;
    while (bb.remaining() > 12) {
      String type = new String(new byte[] {bb.get(), bb.get(), bb.get(), bb.get()}, "US-ASCII");
      long size = bb.getLong();
      int start = bb.position();
      if (size < 0) size = bb.remaining();
      switch (type) {
        case "kuki": cookie = new byte[(int) size]; bb.get(cookie); break;
        case "pakt": {
          long packets = bb.getLong(); bb.getLong(); bb.getInt(); bb.getInt();
          sizes = new long[(int) packets];
          for (int i = 0; i < packets; i++) {
            long v = 0; int c;
            do { c = bb.get() & 0xff; v = (v << 7) | (c & 0x7f); } while ((c & 0x80) != 0);
            sizes[i] = v;
          }
          break;
        }
        case "data": bb.getInt(); data = new byte[(int) size - 4]; bb.get(data); break;
        default: break;
      }
      bb.position((int) (start + size));
    }
    // The cookie may be wrapped in 'frma' + 'alac' atoms; the config is the last 24 bytes before any 'chan'.
    ByteBuffer ck = ByteBuffer.wrap(cookie);
    int base = 0;
    for (int i = 0; i + 4 <= cookie.length; i++)
      if (cookie[i] == 'a' && cookie[i + 1] == 'l' && cookie[i + 2] == 'a' && cookie[i + 3] == 'c') base = i + 8;
    int frameLength = ck.getInt(base);
    int bitDepth = cookie[base + 5], pb = cookie[base + 6] & 0xff, mb = cookie[base + 7] & 0xff,
        kb = cookie[base + 8] & 0xff, ch = cookie[base + 9], maxRun = ck.getShort(base + 10) & 0xffff;
    System.out.printf("config: frame %d, %d bit, pb %d mb %d kb %d, %d ch, maxRun %d, %d packets%n",
        frameLength, bitDepth, pb, mb, kb, ch, maxRun, sizes.length);
    Alac dec = new Alac(frameLength, bitDepth, pb, mb, kb, ch, maxRun);
    short[] out = new short[frameLength * 2];
    int off = 0, frame = 0, mismatches = 0, compared = 0;
    long t0 = System.nanoTime();
    for (long sz : sizes) {
      int got = dec.decode(data, off, (int) sz, out);
      for (int i = 0; i < got * 2 && frame * 2 + i < pcm.length; i++) {
        compared++;
        if (out[i] != pcm[frame * 2 + i]) mismatches++;
      }
      frame += got;
      off += sz;
    }
    double ms = (System.nanoTime() - t0) / 1e6;
    System.out.printf("decoded %d frames in %.1f ms; compared %d samples, %d mismatches%n", frame, ms, compared, mismatches);
    if (mismatches != 0 || compared < pcm.length - frameLength * 2) { System.out.println("FAIL"); System.exit(1); }
    System.out.println("PASS");
  }

  static void writeWav(File f, short[] pcm, int rate) throws IOException {
    ByteBuffer b = ByteBuffer.allocate(44 + pcm.length * 2).order(ByteOrder.LITTLE_ENDIAN);
    b.put("RIFF".getBytes()).putInt(36 + pcm.length * 2).put("WAVE".getBytes());
    b.put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 2).putInt(rate)
        .putInt(rate * 4).putShort((short) 4).putShort((short) 16);
    b.put("data".getBytes()).putInt(pcm.length * 2);
    for (short s : pcm) b.putShort(s);
    Files.write(f.toPath(), b.array());
  }
}
