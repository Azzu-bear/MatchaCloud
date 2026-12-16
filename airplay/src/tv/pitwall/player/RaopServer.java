package tv.pitwall.player;

import android.graphics.BitmapFactory;
import android.util.Base64;
import android.util.Log;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * An AirPlay 1 (RAOP) audio receiver: RTSP control on TCP, RTP audio on UDP, AES-encrypted ALAC
 * frames, plus the track text, artwork and progress the phone sends.
 */
final class RaopServer {
  private static final String TAG = "PitWallRaop";

  interface Listener {
    void onSessionStarted();
    void onSessionEnded();
  }

  private final byte[] mac;
  private final Listener listener;
  private final PrivateKey key;
  private final AudioOut audio = new AudioOut();
  private ServerSocket server;
  private volatile boolean running;
  private volatile Session active;
  final Dacp dacp;

  RaopServer(byte[] mac, Listener listener, Dacp dacp) throws Exception {
    this.mac = mac;
    this.listener = listener;
    this.dacp = dacp;
    this.key = Keys.airport();
  }

  int start(int preferredPort) throws IOException {
    try {
      server = new ServerSocket(preferredPort);
    } catch (IOException e) {
      server = new ServerSocket(0);
    }
    running = true;
    Thread t = new Thread(() -> {
      while (running) {
        try {
          Socket s = server.accept();
          new Thread(new Session(s), "PitWallRtsp").start();
        } catch (IOException e) {
          if (running) Log.w(TAG, "accept", e);
        }
      }
    }, "PitWallAccept");
    t.start();
    return server.getLocalPort();
  }

  void stop() {
    running = false;
    try { if (server != null) server.close(); } catch (IOException ignored) { }
    Session s = active;
    if (s != null) s.close();
  }

  /** One RTSP connection from a phone. */
  private final class Session implements Runnable {
    private final Socket socket;
    private DatagramSocket audioSock, controlSock, timingSock;
    private InetAddress client;
    private int clientTimingPort;
    private byte[] aesKey, aesIv;
    private Alac alac;
    private boolean pcm;
    private volatile boolean open = true;
    private boolean started;
    private int packets;
    private volatile boolean waitingAfterFlush;
    private int resent, resendCounter, clientControlPort;
    private long statsAt;

    Session(Socket s) { socket = s; client = s.getInetAddress(); }

    @Override public void run() {
      try {
        socket.setTcpNoDelay(true);
        InputStream in = new BufferedInputStream(socket.getInputStream());
        OutputStream out = socket.getOutputStream();
        while (open) {
          String line = readLine(in);
          if (line == null) break;
          if (line.isEmpty()) continue;
          String[] req = line.split(" ");
          String method = req[0];
          Map<String, String> h = new HashMap<>();
          for (String l; (l = readLine(in)) != null && !l.isEmpty(); ) {
            int c = l.indexOf(':');
            if (c > 0) h.put(l.substring(0, c).trim().toLowerCase(Locale.US), l.substring(c + 1).trim());
          }
          int len = h.containsKey("content-length") ? Integer.parseInt(h.get("content-length")) : 0;
          byte[] body = new byte[len];
          for (int r = 0; r < len; ) {
            int n = in.read(body, r, len - r);
            if (n < 0) throw new EOFException();
            r += n;
          }
          StringBuilder extra = new StringBuilder();
          byte[] respBody = null;
          String chal = h.get("apple-challenge");
          if (chal != null) extra.append("Apple-Response: ").append(appleResponse(chal)).append("\r\n");
          if (h.containsKey("dacp-id") && h.containsKey("active-remote"))
            dacp.setRemote(h.get("dacp-id"), h.get("active-remote"), client);
          String status = "200 OK";
          switch (method) {
            case "OPTIONS":
              extra.append("Public: ANNOUNCE, SETUP, RECORD, PAUSE, FLUSH, TEARDOWN, OPTIONS, GET_PARAMETER, SET_PARAMETER\r\n");
              break;
            case "ANNOUNCE":
              announce(new String(body, StandardCharsets.UTF_8));
              claim();
              break;
            case "SETUP":
              extra.append(setup(h.get("transport"))).append("Session: 1\r\n");
              break;
            case "RECORD":
              extra.append("Audio-Latency: 11025\r\n");
              record();
              break;
            case "FLUSH":
              audio.flush();
              NowPlaying.setPlaying(false);
              waitingAfterFlush = true;
              break;
            case "SET_PARAMETER":
              setParameter(h.get("content-type"), body);
              break;
            case "GET_PARAMETER":
              respBody = ("volume: " + NowPlaying.volume + "\r\n").getBytes(StandardCharsets.UTF_8);
              extra.append("Content-Type: text/parameters\r\n");
              break;
            case "TEARDOWN":
              open = false;
              break;
            case "POST":
              // AirPlay 2 pairing and auth: not supported, which tells the phone to use AirPlay 1
            default:
              status = "404 Not Found";
              break;
          }
          if (!"TEARDOWN".equals(method)) Log.d(TAG, method + " " + (req.length > 1 ? req[1] : "") + " -> " + status);
          StringBuilder resp = new StringBuilder("RTSP/1.0 " + status + "\r\n");
          if (h.containsKey("cseq")) resp.append("CSeq: ").append(h.get("cseq")).append("\r\n");
          resp.append("Server: AirTunes/105.1\r\n").append("Audio-Jack-Status: connected; type=analog\r\n").append(extra);
          resp.append("Content-Length: ").append(respBody == null ? 0 : respBody.length).append("\r\n\r\n");
          out.write(resp.toString().getBytes(StandardCharsets.UTF_8));
          if (respBody != null) out.write(respBody);
          out.flush();
        }
      } catch (Exception e) {
        Log.w(TAG, "session ended: " + e);
      } finally {
        close();
      }
    }

    /** A new phone takes over from whichever one was playing. */
    private void claim() {
      Session old = active;
      active = this;
      if (old != null && old != this) old.close();
    }

    private void announce(String sdp) throws Exception {
      String rtpmap = "", fmtp = "", sender = "";
      for (String l : sdp.split("\r?\n")) {
        if (l.startsWith("a=rtpmap:")) rtpmap = l.substring(9);
        else if (l.startsWith("a=fmtp:")) fmtp = l.substring(7);
        else if (l.startsWith("a=rsaaeskey:")) {
          Cipher c = Cipher.getInstance("RSA/ECB/OAEPWithSHA-1AndMGF1Padding");
          c.init(Cipher.DECRYPT_MODE, key);
          aesKey = c.doFinal(Base64.decode(l.substring(12).trim(), Base64.DEFAULT));
        } else if (l.startsWith("a=aesiv:")) aesIv = Base64.decode(l.substring(8).trim(), Base64.DEFAULT);
        else if (l.startsWith("i=")) sender = l.substring(2).trim();
      }
      pcm = rtpmap.contains("L16");
      alac = pcm ? null : Alac.fromFmtp(fmtp);
      Log.i(TAG, "announce: " + rtpmap + " encrypted=" + (aesKey != null) + " from " + sender);
      // Coming back from a pause on the same device: keep the song and art up. Anything else, a
      // new session or a different device taking over, starts clean so no old art is left behind.
      boolean sameDevice;
      synchronized (NowPlaying.class) { sameDevice = NowPlaying.away && sender.equals(NowPlaying.sender); }
      if (!sameDevice) NowPlaying.clear();
      NowPlaying.setConnected(true, sender);
      Log.i(TAG, "connected=" + NowPlaying.connected);
    }

    private String setup(String transport) throws IOException {
      int controlPort = 0;
      if (transport != null) for (String p : transport.split(";")) {
        if (p.startsWith("control_port=")) controlPort = Integer.parseInt(p.substring(13));
        if (p.startsWith("timing_port=")) clientTimingPort = Integer.parseInt(p.substring(12));
      }
      clientControlPort = controlPort;
      audioSock = new DatagramSocket();
      audioSock.setReceiveBufferSize(1 << 18);
      controlSock = new DatagramSocket();
      timingSock = new DatagramSocket();
      audio.setResender(this::requestResend);
      new Thread(() -> receive(audioSock, false), "PitWallRtp").start();
      new Thread(() -> receive(controlSock, true), "PitWallCtl").start();
      new Thread(this::timing, "PitWallTiming").start();
      return "Transport: RTP/AVP/UDP;unicast;mode=record;server_port=" + audioSock.getLocalPort()
          + ";control_port=" + controlSock.getLocalPort() + ";timing_port=" + timingSock.getLocalPort() + "\r\n";
    }

    private void record() {
      Log.i(TAG, "record; connected=" + NowPlaying.connected);
      audio.start();
      audio.setVolume(NowPlaying.volume);
      NowPlaying.setPlaying(true);
      if (!started) {
        started = true;
        listener.onSessionStarted();
      }
    }

    private void setParameter(String type, byte[] body) {
      if (type == null) return;
      if (type.startsWith("text/parameters")) {
        for (String l : new String(body, StandardCharsets.UTF_8).split("\r?\n")) {
          if (l.startsWith("volume:")) {
            float v = Float.parseFloat(l.substring(7).trim());
            NowPlaying.setVolume(v);
            audio.setVolume(v);
          } else if (l.startsWith("progress:")) {
            String[] p = l.substring(9).trim().split("/");
            if (p.length == 3)
              NowPlaying.setProgress(Long.parseLong(p[0]), Long.parseLong(p[1]), Long.parseLong(p[2]));
          }
        }
      } else if (type.startsWith("application/x-dmap-tagged")) {
        String[] t = new String[3];
        dmap(body, 0, body.length, t);
        NowPlaying.setText(t[0], t[1], t[2]);
        NowPlaying.setPlaying(true);
      } else if (type.startsWith("image/")) {
        NowPlaying.setArtwork(body.length == 0 ? null : BitmapFactory.decodeByteArray(body, 0, body.length));
      }
    }

    /** Reads track name, artist and album from DMAP tags, descending into containers. */
    private void dmap(byte[] b, int off, int end, String[] t) {
      while (off + 8 <= end) {
        String code = new String(b, off, 4, StandardCharsets.US_ASCII);
        int len = ((b[off + 4] & 0xff) << 24) | ((b[off + 5] & 0xff) << 16) | ((b[off + 6] & 0xff) << 8) | (b[off + 7] & 0xff);
        int data = off + 8;
        if (len < 0 || data + len > end) return;
        switch (code) {
          case "mlit": case "mlcl": case "mdcl": dmap(b, data, data + len, t); break;
          case "minm": t[0] = new String(b, data, len, StandardCharsets.UTF_8); break;
          case "asar": t[1] = new String(b, data, len, StandardCharsets.UTF_8); break;
          case "asal": t[2] = new String(b, data, len, StandardCharsets.UTF_8); break;
          default: break;
        }
        off = data + len;
      }
    }

    /** Asks the phone to send packets again; they come back on the control port as type 0x56. */
    private void requestResend(int seq, int count) {
      DatagramSocket sock = controlSock;
      if (sock == null || clientControlPort == 0 || !open) return;
      int n = ++resendCounter;
      byte[] b = {(byte) 0x80, (byte) 0xD5, (byte) (n >> 8), (byte) n,
          (byte) (seq >> 8), (byte) seq, (byte) (count >> 8), (byte) count};
      try {
        sock.send(new DatagramPacket(b, b.length, client, clientControlPort));
      } catch (Exception e) {
        Log.w(TAG, "resend request: " + e);
      }
    }

    private void receive(DatagramSocket sock, boolean control) {
      byte[] buf = new byte[2048];
      short[] pcmOut = new short[(alac != null ? alac.frameLength() : 352) * 2 + 16];
      DatagramPacket p = new DatagramPacket(buf, buf.length);
      Cipher cipher = null;
      try {
        if (aesKey != null) cipher = Cipher.getInstance("AES/CBC/NoPadding");
        SecretKeySpec ks = aesKey == null ? null : new SecretKeySpec(aesKey, "AES");
        while (open) {
          sock.receive(p);
          int len = p.getLength();
          if (len < 12) continue;
          int type = buf[1] & 0x7f;
          int off;
          if (!control && type == 0x60) off = 12;
          else if (control && type == 0x56 && len > 16) off = 16; // a resent audio packet
          else continue;
          int n = len - off;
          byte[] payload = new byte[n];
          System.arraycopy(buf, off, payload, 0, n);
          if (cipher != null) {
            int enc = n & ~15;
            if (enc > 0) {
              cipher.init(Cipher.DECRYPT_MODE, ks, new IvParameterSpec(aesIv));
              cipher.update(payload, 0, enc, payload, 0);
            }
          }
          short[] frame;
          if (pcm) {
            frame = new short[n / 2];
            for (int i = 0; i < frame.length; i++) frame[i] = (short) (((payload[2 * i] & 0xff) << 8) | (payload[2 * i + 1] & 0xff));
          } else {
            int got = alac.decode(payload, 0, n, pcmOut);
            frame = Arrays.copyOf(pcmOut, got * 2);
          }
          // sequence number and RTP time of this packet (a resent packet carries a second header)
          int h = control ? 4 : 0;
          int seq = ((buf[h + 2] & 0xff) << 8) | (buf[h + 3] & 0xff);
          long rtp = ((buf[h + 4] & 0xffL) << 24) | ((buf[h + 5] & 0xffL) << 16) | ((buf[h + 6] & 0xffL) << 8) | (buf[h + 7] & 0xffL);
          audio.put(seq, rtp, frame);
          if (control) resent++;
          long now = android.os.SystemClock.elapsedRealtime();
          if (now - statsAt > 10000) {
            statsAt = now;
            Log.i("PitWallStats", "packets=" + packets + " resentIn=" + resent + " " + audio.stats());
          }
          if (waitingAfterFlush) {
            // audio is flowing again after a pause or seek
            waitingAfterFlush = false;
            NowPlaying.setPlaying(true);
          }
          if ((++packets & 255) == 1) Log.i(TAG, "audio packets: " + packets + " (" + frame.length / 2 + " frames)");
        }
      } catch (Exception e) {
        if (open) Log.w(TAG, "receive: " + e);
      }
    }

    /** Answers the phone's clock requests and sends ours, so it sees a live receiver. */
    private void timing() {
      byte[] buf = new byte[128];
      DatagramPacket p = new DatagramPacket(buf, buf.length);
      try {
        timingSock.setSoTimeout(3000);
        while (open) {
          if (client != null && clientTimingPort > 0) {
            byte[] q = new byte[32];
            q[0] = (byte) 0x80; q[1] = (byte) 0xd2; q[3] = 7;
            ntp(q, 24);
            timingSock.send(new DatagramPacket(q, 32, client, clientTimingPort));
          }
          try {
            timingSock.receive(p);
          } catch (SocketTimeoutException e) {
            continue;
          }
          if (p.getLength() >= 32 && (buf[1] & 0x7f) == 0x52) {
            byte[] r = new byte[32];
            r[0] = (byte) 0x80; r[1] = (byte) 0xd3; r[3] = 7;
            System.arraycopy(buf, 24, r, 8, 8);
            ntp(r, 16);
            ntp(r, 24);
            timingSock.send(new DatagramPacket(r, 32, p.getAddress(), p.getPort()));
          }
        }
      } catch (Exception e) {
        if (open) Log.w(TAG, "timing: " + e);
      }
    }

    synchronized void close() {
      Log.i(TAG, "close: active=" + (active == this) + " started=" + started + " packets=" + packets);
      boolean wasOpen = open || started;
      open = false;
      for (DatagramSocket d : new DatagramSocket[] {audioSock, controlSock, timingSock}) if (d != null) d.close();
      try { socket.close(); } catch (IOException ignored) { }
      if (active == this) {
        active = null;
        audio.stop();
        NowPlaying.setConnected(false, null);
        if (started && wasOpen) listener.onSessionEnded();
      }
      started = false;
    }

    private String appleResponse(String challenge) throws Exception {
      byte[] ch = Base64.decode(challenge, Base64.DEFAULT);
      byte[] ip = socket.getLocalAddress().getAddress();
      byte[] data = new byte[Math.max(32, ch.length + ip.length + mac.length)];
      System.arraycopy(ch, 0, data, 0, ch.length);
      System.arraycopy(ip, 0, data, ch.length, ip.length);
      System.arraycopy(mac, 0, data, ch.length + ip.length, mac.length);
      Signature s = Signature.getInstance("NONEwithRSA");
      s.initSign(key);
      s.update(data);
      return Base64.encodeToString(s.sign(), Base64.NO_WRAP).replace("=", "");
    }
  }

  private static void ntp(byte[] b, int off) {
    long ms = System.currentTimeMillis();
    long secs = ms / 1000 + 2208988800L;
    long frac = ((ms % 1000) << 32) / 1000;
    for (int i = 0; i < 4; i++) b[off + i] = (byte) (secs >>> (24 - 8 * i));
    for (int i = 0; i < 4; i++) b[off + 4 + i] = (byte) (frac >>> (24 - 8 * i));
  }

  private static String readLine(InputStream in) throws IOException {
    ByteArrayOutputStream b = new ByteArrayOutputStream();
    int c;
    while ((c = in.read()) != -1) {
      if (c == '\n') break;
      if (c != '\r') b.write(c);
    }
    if (c == -1 && b.size() == 0) return null;
    return b.toString("UTF-8");
  }
}
