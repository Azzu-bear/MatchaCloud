package tv.pitwall.player;

/**
 * Apple Lossless (ALAC) decoder for 16-bit mono or stereo frames, the format an iPhone sends over
 * AirPlay. Written from the published ALAC bitstream format: adaptive Golomb residuals, a dynamic
 * linear predictor per channel, and mid/side un-mixing for stereo.
 */
public final class Alac {
  private final int frameLength, bitDepth, pb, mb, kb, channels, maxRun;
  private final int[] predictor, mixU, mixV;
  private final short[] coefsU = new short[32], coefsV = new short[32];

  public Alac(int frameLength, int bitDepth, int pb, int mb, int kb, int channels, int maxRun) {
    this.frameLength = frameLength;
    this.bitDepth = bitDepth;
    this.pb = pb;
    this.mb = mb;
    this.kb = kb;
    this.channels = channels;
    this.maxRun = maxRun;
    predictor = new int[frameLength];
    mixU = new int[frameLength];
    mixV = new int[frameLength];
  }

  /** From an AirPlay SDP "a=fmtp:96 352 0 16 40 10 14 2 255 0 0 44100" line's numbers. */
  public static Alac fromFmtp(String fmtp) {
    String[] p = fmtp.trim().split("\\s+");
    // p[0] is the payload type
    return new Alac(Integer.parseInt(p[1]), Integer.parseInt(p[3]), Integer.parseInt(p[4]),
        Integer.parseInt(p[5]), Integer.parseInt(p[6]), Integer.parseInt(p[7]), Integer.parseInt(p[8]));
  }

  public int frameLength() { return frameLength; }

  /**
   * Decodes one frame into interleaved stereo 16-bit samples (mono is duplicated).
   * @return the number of sample frames written
   */
  public int decode(byte[] src, int off, int len, short[] out) {
    byte[] in = new byte[len + 8]; // padding so 32-bit look-ahead reads never run off the end
    System.arraycopy(src, off, in, 0, len);
    Bits b = new Bits(in, len);
    int written = 0;
    while (b.pos < b.limitBits) {
      int tag = b.read(3);
      if (tag == 7) break; // ID_END
      if (tag == 0 || tag == 1 || tag == 3) { // SCE, CPE, LFE
        int n = tag == 1 ? decodePair(b, out) : decodeSingle(b, out);
        written = Math.max(written, n);
      } else if (tag == 4) { // DSE: skip data
        b.read(4);
        int align = b.read(1);
        int count = b.read(8);
        if (count == 255) count += b.read(8);
        if (align != 0) b.alignByte();
        b.pos += count * 8;
      } else if (tag == 6) { // FIL
        int count = b.read(4);
        if (count == 15) count += b.read(8) - 1;
        b.pos += count * 8;
      } else {
        break; // CCE, PCE: not used by AirPlay
      }
    }
    return written;
  }

  private int decodeSingle(Bits b, short[] out) {
    b.read(4);  // element instance tag
    b.read(12); // unused
    int header = b.read(4);
    int partial = header >> 3, bytesShifted = (header >> 1) & 3, escape = header & 1;
    int chanBits = bitDepth - bytesShifted * 8;
    int numSamples = frameLength;
    if (partial != 0) numSamples = (b.read(16) << 16) | b.read(16);
    if (numSamples > frameLength) throw new IllegalStateException("frame too long: " + numSamples);
    if (escape == 0) {
      b.read(8); b.read(8); // mixBits, mixRes: unused for mono
      int h = b.read(8);
      int mode = h >> 4, denShift = h & 15;
      h = b.read(8);
      int pbFactor = h >> 5, num = h & 31;
      for (int i = 0; i < num; i++) coefsU[i] = (short) b.read(16);
      if (bytesShifted != 0) b.pos += bytesShifted * 8 * numSamples;
      dynDecomp(b, predictor, numSamples, chanBits, (pb * pbFactor) / 4);
      if (mode == 0) unpcBlock(predictor, mixU, numSamples, coefsU, num, chanBits, denShift);
      else {
        unpcBlock(predictor, predictor, numSamples, null, 31, chanBits, 0);
        unpcBlock(predictor, mixU, numSamples, coefsU, num, chanBits, denShift);
      }
    } else {
      int shift = 32 - bitDepth;
      for (int i = 0; i < numSamples; i++) mixU[i] = (b.read(bitDepth) << shift) >> shift;
    }
    for (int i = 0; i < numSamples; i++) {
      short s = (short) mixU[i];
      out[2 * i] = s;
      out[2 * i + 1] = s;
    }
    return numSamples;
  }

  private int decodePair(Bits b, short[] out) {
    b.read(4);  // element instance tag
    b.read(12); // unused
    int header = b.read(4);
    int partial = header >> 3, bytesShifted = (header >> 1) & 3, escape = header & 1;
    int chanBits = bitDepth - bytesShifted * 8 + 1;
    int numSamples = frameLength;
    if (partial != 0) numSamples = (b.read(16) << 16) | b.read(16);
    if (numSamples > frameLength) throw new IllegalStateException("frame too long: " + numSamples);
    int mixBits = 0, mixRes = 0;
    if (escape == 0) {
      mixBits = b.read(8);
      mixRes = (byte) b.read(8);
      int h = b.read(8);
      int modeU = h >> 4, denShiftU = h & 15;
      h = b.read(8);
      int pbFactorU = h >> 5, numU = h & 31;
      for (int i = 0; i < numU; i++) coefsU[i] = (short) b.read(16);
      h = b.read(8);
      int modeV = h >> 4, denShiftV = h & 15;
      h = b.read(8);
      int pbFactorV = h >> 5, numV = h & 31;
      for (int i = 0; i < numV; i++) coefsV[i] = (short) b.read(16);
      if (bytesShifted != 0) b.pos += bytesShifted * 8 * 2 * numSamples;

      dynDecomp(b, predictor, numSamples, chanBits, (pb * pbFactorU) / 4);
      if (modeU == 0) unpcBlock(predictor, mixU, numSamples, coefsU, numU, chanBits, denShiftU);
      else {
        unpcBlock(predictor, predictor, numSamples, null, 31, chanBits, 0);
        unpcBlock(predictor, mixU, numSamples, coefsU, numU, chanBits, denShiftU);
      }
      dynDecomp(b, predictor, numSamples, chanBits, (pb * pbFactorV) / 4);
      if (modeV == 0) unpcBlock(predictor, mixV, numSamples, coefsV, numV, chanBits, denShiftV);
      else {
        unpcBlock(predictor, predictor, numSamples, null, 31, chanBits, 0);
        unpcBlock(predictor, mixV, numSamples, coefsV, numV, chanBits, denShiftV);
      }
    } else {
      int shift = 32 - bitDepth;
      for (int i = 0; i < numSamples; i++) {
        mixU[i] = (b.read(bitDepth) << shift) >> shift;
        mixV[i] = (b.read(bitDepth) << shift) >> shift;
      }
    }
    // un-mix to left/right
    if (mixRes != 0) {
      for (int i = 0; i < numSamples; i++) {
        int u = mixU[i], v = mixV[i];
        int l = u + v - ((mixRes * v) >> mixBits);
        int r = l - v;
        out[2 * i] = (short) l;
        out[2 * i + 1] = (short) r;
      }
    } else {
      for (int i = 0; i < numSamples; i++) {
        out[2 * i] = (short) mixU[i];
        out[2 * i + 1] = (short) mixV[i];
      }
    }
    return numSamples;
  }

  // ---- adaptive Golomb residual decoding ----
  private static final int QBSHIFT = 9, QB = 1 << QBSHIFT, MMULSHIFT = 2;
  private static final int MDENSHIFT = QBSHIFT - MMULSHIFT - 1, MOFF = 1 << (MDENSHIFT - 2);
  private static final int BITOFF = 24, MAX_PREFIX = 9, N_MAX_MEAN_CLAMP = 0xffff;

  private void dynDecomp(Bits b, int[] pc, int numSamples, int maxSize, int pbLocal) {
    long mbv = mb; // mean, kept unsigned
    int wb = (1 << kb) - 1;
    int zmode = 0, c = 0;
    while (c < numSamples) {
      if (b.pos >= b.limitBits) throw new IllegalStateException("ran off the end of the frame");
      int m = (int) (mbv >>> QBSHIFT);
      int k = 31 - Integer.numberOfLeadingZeros(m + 3);
      k = Math.min(k, kb);
      m = (1 << k) - 1;
      long n = getBits32(b, m, k, maxSize) & 0xffffffffL;
      long nd = n + zmode;
      int del = (int) ((nd + 1) >> 1);
      if ((nd & 1) != 0) del = -del;
      pc[c++] = del;
      mbv = (pbLocal * (n + zmode) + mbv - ((pbLocal * mbv) >> QBSHIFT)) & 0xffffffffL;
      if (n > N_MAX_MEAN_CLAMP) mbv = N_MAX_MEAN_CLAMP;
      zmode = 0;
      if (((mbv << MMULSHIFT) < QB) && c < numSamples) {
        zmode = 1;
        int kk = Integer.numberOfLeadingZeros((int) mbv) - BITOFF + (int) ((mbv + MOFF) >> MDENSHIFT);
        int mz = ((1 << kk) - 1) & wb;
        int run = getBits16(b, mz, kk);
        if (c + run > numSamples) throw new IllegalStateException("zero run too long");
        for (int j = 0; j < run; j++) pc[c++] = 0;
        if (run >= 65535) zmode = 0;
        mbv = 0;
      }
    }
  }

  /** Residual with a unary prefix and k-bit suffix, or an escaped raw value. */
  private static int getBits32(Bits b, int m, int k, int maxBits) {
    int stream = b.peek32() << (b.pos & 7);
    int pre = Integer.numberOfLeadingZeros(~stream);
    if (pre >= MAX_PREFIX) {
      b.pos += MAX_PREFIX;
      int v = b.read(maxBits);
      return v;
    }
    int pos = b.pos + pre + 1;
    int result = pre;
    if (k != 1) {
      int s = stream << (pre + 1);
      int v = s >>> (32 - k);
      pos += k - 1;
      result = pre * m;
      if (v >= 2) {
        result += v - 1;
        pos += 1;
      }
    }
    b.pos = pos;
    return result;
  }

  /** Zero-run length: same shape with a 16-bit escape. */
  private static int getBits16(Bits b, int m, int k) {
    int stream = b.peek32() << (b.pos & 7);
    int pre = Integer.numberOfLeadingZeros(~stream);
    if (pre >= MAX_PREFIX) {
      b.pos += MAX_PREFIX;
      return b.read(16);
    }
    int s = stream << (pre + 1);
    int v = k == 0 ? 0 : s >>> (32 - k);
    int pos = b.pos + pre + 1 + k;
    int result = pre * m + v - 1;
    if (v < 2) {
      result -= v - 1;
      pos -= 1;
    }
    b.pos = pos;
    return result;
  }

  // ---- dynamic predictor ----
  private static int signOf(int i) { return Integer.signum(i); }

  private static void unpcBlock(int[] pc1, int[] out, int num, short[] coefs, int numActive, int chanBits, int denShift) {
    int chanShift = 32 - chanBits;
    out[0] = pc1[0];
    if (numActive == 0) {
      if (num > 1 && pc1 != out) System.arraycopy(pc1, 1, out, 1, num - 1);
      return;
    }
    if (numActive == 31) {
      int prev = out[0];
      for (int j = 1; j < num; j++) {
        int del = pc1[j] + prev;
        prev = (del << chanShift) >> chanShift;
        out[j] = prev;
      }
      return;
    }
    int denHalf = 1 << (denShift - 1);
    for (int j = 1; j <= numActive && j < num; j++) {
      int del = pc1[j] + out[j - 1];
      out[j] = (del << chanShift) >> chanShift;
    }
    int lim = numActive + 1;
    for (int j = lim; j < num; j++) {
      int sum = 0;
      int top = out[j - lim];
      int p = j - 1;
      for (int k = 0; k < numActive; k++) sum += coefs[k] * (out[p - k] - top);
      int del = pc1[j];
      int del0 = del;
      int sg = signOf(del);
      del += top + ((sum + denHalf) >> denShift);
      out[j] = (del << chanShift) >> chanShift;
      if (sg > 0) {
        for (int k = numActive - 1; k >= 0; k--) {
          int dd = top - out[p - k];
          int sgn = signOf(dd);
          coefs[k] -= sgn;
          del0 -= (numActive - k) * ((sgn * dd) >> denShift);
          if (del0 <= 0) break;
        }
      } else if (sg < 0) {
        for (int k = numActive - 1; k >= 0; k--) {
          int dd = top - out[p - k];
          int sgn = signOf(dd);
          coefs[k] += sgn;
          del0 -= (numActive - k) * ((-sgn * dd) >> denShift);
          if (del0 >= 0) break;
        }
      }
    }
  }

  /** MSB-first bit reader over a padded buffer. */
  static final class Bits {
    final byte[] buf;
    final int limitBits;
    int pos;

    Bits(byte[] buf, int len) { this.buf = buf; this.limitBits = len * 8; }

    int peek32() {
      int i = pos >>> 3;
      return ((buf[i] & 0xff) << 24) | ((buf[i + 1] & 0xff) << 16) | ((buf[i + 2] & 0xff) << 8) | (buf[i + 3] & 0xff);
    }

    int read(int n) {
      if (n == 0) return 0;
      int i = pos >>> 3;
      long v = 0;
      for (int k = 0; k < 5; k++) v = (v << 8) | (buf[i + k] & 0xff);
      v = (v >>> (40 - (pos & 7) - n)) & ((1L << n) - 1);
      pos += n;
      return (int) v;
    }

    void alignByte() { pos = (pos + 7) & ~7; }
  }
}
