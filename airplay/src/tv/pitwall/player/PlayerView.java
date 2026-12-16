package tv.pitwall.player;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;

/**
 * "Matcha Cloud": an original retro handheld player drawn in code. A matcha-green unibody with a dark
 * screen (album art beside the track details, a progress bar), and a ridged graphite dial whose
 * four sides light up as the TV remote is used.
 */
final class PlayerView extends View {
  static final int NONE = 0, UP = 1, DOWN = 2, LEFT = 3, RIGHT = 4, CENTER = 5;

  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
  private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF r = new RectF();
  private final Path path = new Path();
  private Bitmap blurSource, blurred;
  private int pressed = NONE;
  private long pressedAt;
  private String status = "";
  private final android.content.SharedPreferences prefs;
  private boolean lyricsOn;
  private float shift;            // how far the player has slid right to make room for lyrics
  private int lastIdx = -2;       // lyric line shown last frame
  private float scroll;           // eases to 0 after the lines move up
  private final Paint lyric = new Paint(Paint.ANTI_ALIAS_FLAG);
  // earphone bounce: a spring kicked on each beat
  private float bounceY, bounceV, levelAvg;
  private long lastKick, lastFrame;

  PlayerView(Context c) {
    super(c);
    prefs = c.getSharedPreferences("player", Context.MODE_PRIVATE);
    lyricsOn = prefs.getBoolean("lyrics", true);
    lyric.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    setKeepScreenOn(true);
    text.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
  }

  void flash(int which) {
    pressed = which;
    pressedAt = SystemClock.uptimeMillis();
    invalidate();
  }

  void setStatus(String s) { if (!s.equals(status)) { status = s; invalidate(); } }

  String status() { return status; }

  void toggleLyrics() {
    lyricsOn = !lyricsOn;
    prefs.edit().putBoolean("lyrics", lyricsOn).apply();
    setStatus(lyricsOn ? "Lyrics on" : "Lyrics off");
    postDelayed(() -> setStatus(""), 1800);
  }

  @Override protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight();
    float u = h / 1080f; // design units: a 1920x1080 screen
    String title, artist, album, sender;
    Bitmap art;
    boolean connected, playing;
    float volume;
    synchronized (NowPlaying.class) {
      title = NowPlaying.title; artist = NowPlaying.artist; album = NowPlaying.album;
      sender = NowPlaying.sender; art = NowPlaying.artwork;
      connected = NowPlaying.connected; playing = NowPlaying.playing; volume = NowPlaying.volume;
    }
    double[] pos = NowPlaying.position();

    drawBackdrop(c, w, h, art);

    // ---- body ----
    float bw = 560 * u, bh = 900 * u;
    if (connected && !title.isEmpty()) Lyrics.request(title, artist, album);
    // the panel only opens once there are lyrics to show; otherwise the player stays centred
    Lyrics.State ls = Lyrics.state;
    boolean showLyrics = lyricsOn && connected && (ls == Lyrics.State.SYNCED || ls == Lyrics.State.PLAIN);
    shift += ((showLyrics ? 190 * u : 0) - shift) * 0.15f;
    float bx = (w - bw) / 2f + shift, by = (h - bh) / 2f;
    if (showLyrics || shift > 2 * u) {
      int a = (int) (255 * Math.min(1f, shift / (190 * u)));
      drawLyrics(c, 90 * u, bx - 80 * u, by, by + bh, u, a);
    }
    // shadow
    p.setShader(null);
    for (int i = 0; i < 14; i++) {
      p.setColor(Color.argb(14, 0, 0, 0));
      r.set(bx - i * 2 * u, by + (10 + i * 2) * u, bx + bw + i * 2 * u, by + bh + (14 + i * 3) * u);
      c.drawRoundRect(r, 46 * u, 46 * u, p);
    }
    r.set(bx, by, bx + bw, by + bh);
    // solid matcha body, with small white clouds in the spaces around the screen and dial
    p.setShader(null);
    p.setColor(MATCHA);
    c.drawRoundRect(r, 40 * u, 40 * u, p);
    drawClouds(c, bx, by, u);
    // pit-lane stripe at the top
    p.setColor(0xFFF3EBD3);
    r.set(bx + 40 * u, by + 26 * u, bx + 120 * u, by + 32 * u);
    c.drawRoundRect(r, 3 * u, 3 * u, p);
    text.setColor(0xCCFFFFFF);
    text.setTextSize(18 * u);
    text.setFakeBoldText(true);
    text.setLetterSpacing(0.25f);
    c.drawText("MATCHA CLOUD", bx + bw - 40 * u - text.measureText("MATCHA CLOUD"), by + 36 * u, text);
    text.setLetterSpacing(0f);
    text.setFakeBoldText(false);

    // ---- screen ----
    float sx = bx + 40 * u, sy = by + 56 * u, sw = bw - 80 * u, sh = 400 * u;
    r.set(sx - 8 * u, sy - 8 * u, sx + sw + 8 * u, sy + sh + 8 * u);
    p.setColor(0xFF141A0C);
    c.drawRoundRect(r, 20 * u, 20 * u, p);
    r.set(sx, sy, sx + sw, sy + sh);
    p.setColor(Color.BLACK); p.setShader(new LinearGradient(0, sy, 0, sy + sh, 0xFF1B1D24, 0xFF0B0C10, Shader.TileMode.CLAMP));
    c.drawRoundRect(r, 14 * u, 14 * u, p);
    p.setShader(null);
    c.save();
    c.clipRect(r);
    // header bar
    p.setColor(0xFF262A34);
    c.drawRect(sx, sy, sx + sw, sy + 44 * u, p);
    text.setColor(0xFFE8E8EE);
    text.setTextSize(20 * u);
    text.setFakeBoldText(true);
    String head = connected ? (playing ? "ON AIR" : "PAUSED") : "READY";
    c.drawText(head, sx + (sw - text.measureText(head)) / 2f, sy + 29 * u, text);
    text.setFakeBoldText(false);
    // live dot on the left, AirPlay rings on the right
    p.setColor(connected && playing ? 0xFF3DDC84 : 0xFF6B7080);
    c.drawCircle(sx + 22 * u, sy + 22 * u, 6 * u, p);
    drawSignal(c, sx + sw - 34 * u, sy + 30 * u, u, connected);

    if (!connected) {
      drawIdle(c, sx, sy + 44 * u, sw, sh - 44 * u, u);
    } else {
      // album art
      float as = 170 * u, ax = sx + 22 * u, ay = sy + 70 * u;
      r.set(ax, ay, ax + as, ay + as);
      if (art != null) {
        c.save();
        path.reset();
        path.addRoundRect(r, 10 * u, 10 * u, Path.Direction.CW);
        c.clipPath(path);
        c.drawBitmap(art, null, r, p);
        c.restore();
      } else {
        p.setColor(Color.BLACK); p.setShader(new LinearGradient(ax, ay, ax + as, ay + as, 0xFF3A3F4C, 0xFF1D2028, Shader.TileMode.CLAMP));
        c.drawRoundRect(r, 10 * u, 10 * u, p);
        p.setShader(null);
        drawNote(c, ax + as / 2, ay + as / 2, u);
      }
      // track text
      float tx = ax + as + 22 * u, tw = sx + sw - tx - 18 * u;
      text.setColor(Color.WHITE);
      text.setFakeBoldText(true);
      drawFit(c, title.isEmpty() ? "AirPlay" : title, tx, ay + 44 * u, tw, 30 * u, 20 * u);
      text.setFakeBoldText(false);
      text.setColor(0xFFC9CCD6);
      drawFit(c, artist, tx, ay + 92 * u, tw, 24 * u, 17 * u);
      text.setColor(0xFF8C91A0);
      drawFit(c, album, tx, ay + 132 * u, tw, 22 * u, 16 * u);

      // progress
      float py = sy + 290 * u, px = sx + 22 * u, pw = sw - 44 * u;
      r.set(px, py, px + pw, py + 12 * u);
      p.setColor(0xFF2E323D);
      c.drawRoundRect(r, 6 * u, 6 * u, p);
      float frac = pos[1] > 0 ? (float) (pos[0] / pos[1]) : 0f;
      r.set(px, py, px + Math.max(12 * u, pw * frac), py + 12 * u);
      p.setColor(Color.BLACK); p.setShader(new LinearGradient(px, 0, px + pw, 0, 0xFF8FB04F, 0xFFD4E49B, Shader.TileMode.CLAMP));
      c.drawRoundRect(r, 6 * u, 6 * u, p);
      p.setShader(null);
      text.setColor(0xFFB8BCC8);
      text.setTextSize(18 * u);
      c.drawText(time(pos[0]), px, py + 42 * u, text);
      String rem = pos[1] > 0 ? "-" + time(pos[1] - pos[0]) : "";
      c.drawText(rem, px + pw - text.measureText(rem), py + 42 * u, text);
      // volume pips
      float vx = sx + sw / 2f - 70 * u, vy = py + 34 * u;
      int lit = volume <= -30 ? 0 : Math.round((volume + 30f) / 30f * 10f);
      for (int i = 0; i < 10; i++) {
        p.setColor(i < lit ? 0xFFC5DA8E : 0xFF3A3E4A);
        r.set(vx + i * 14 * u, vy - (4 + i) * u, vx + i * 14 * u + 9 * u, vy + 4 * u);
        c.drawRoundRect(r, 2 * u, 2 * u, p);
      }
      if (!sender.isEmpty()) {
        text.setColor(0xFF6E7383);
        text.setTextSize(16 * u);
        String from = "from " + sender;
        c.drawText(from, sx + (sw - text.measureText(from)) / 2f, sy + sh - 14 * u, text);
      }
    }
    c.restore();

    // ---- dial ----
    float cx = bx + bw / 2f, cy = by + 690 * u, ro = 168 * u, ri = 66 * u;
    long since = SystemClock.uptimeMillis() - pressedAt;
    boolean lit = pressed != NONE && since < 220;
    // outer ring with knurling
    p.setColor(Color.BLACK); p.setShader(new RadialGradient(cx - 40 * u, cy - 60 * u, ro * 1.4f, 0xFF4A4D55, 0xFF1C1D21, Shader.TileMode.CLAMP));
    c.drawCircle(cx, cy, ro, p);
    p.setShader(null);
    p.setStrokeWidth(2.2f * u);
    p.setStyle(Paint.Style.STROKE);
    for (int i = 0; i < 72; i++) {
      double a = Math.toRadians(i * 5);
      p.setColor(i % 2 == 0 ? 0x55FFFFFF : 0x33000000);
      c.drawLine(cx + (float) Math.cos(a) * (ro - 4 * u), cy + (float) Math.sin(a) * (ro - 4 * u),
          cx + (float) Math.cos(a) * (ro - 16 * u), cy + (float) Math.sin(a) * (ro - 16 * u), p);
    }
    p.setStyle(Paint.Style.FILL);
    // inner track
    p.setColor(0xFF2A2C32);
    c.drawCircle(cx, cy, ro - 20 * u, p);
    if (lit && pressed != CENTER) {
      float start = pressed == UP ? 225 : pressed == RIGHT ? 315 : pressed == DOWN ? 45 : 135;
      p.setColor(0x55B5D46A);
      r.set(cx - (ro - 20 * u), cy - (ro - 20 * u), cx + (ro - 20 * u), cy + (ro - 20 * u));
      c.drawArc(r, start, 90, true, p);
      p.setColor(0xFF2A2C32);
      c.drawCircle(cx, cy, ri + 6 * u, p);
    }
    // labels
    int labelColor = 0xFFD9DCE3;
    drawPlusMinus(c, cx, cy - (ro + ri) / 2f - 4 * u, u, true, labelColor);
    drawPlusMinus(c, cx, cy + (ro + ri) / 2f + 4 * u, u, false, labelColor);
    drawSkip(c, cx - (ro + ri) / 2f - 6 * u, cy, u, false, labelColor);
    drawSkip(c, cx + (ro + ri) / 2f + 6 * u, cy, u, true, labelColor);
    // centre button
    p.setColor(Color.BLACK); p.setShader(new RadialGradient(cx - 18 * u, cy - 22 * u, ri * 1.5f,
        lit && pressed == CENTER ? 0xFFD2E3A0 : 0xFF97B062, 0xFF4E6330, Shader.TileMode.CLAMP));
    c.drawCircle(cx, cy, ri, p);
    p.setShader(null);
    drawPlayPause(c, cx, cy, u, playing);

    drawEarphones(c, bx, by, bw, bh, u);

    // ---- hints on the left ----
    text.setColor(0x99FFFFFF);
    text.setTextSize(22 * u);
    float hx = 70 * u, hy = h - 140 * u;
    if (bx - hx > 300 * u && !showLyrics) {
      c.drawText("OK  play / pause", hx, hy, text);
      c.drawText("◀ ▶  previous / next", hx, hy + 34 * u, text);
      c.drawText("▲ ▼  volume", hx, hy + 68 * u, text);
      c.drawText("≡  lyrics on / off", hx, hy + 102 * u, text);
    }
    if (!status.isEmpty()) {
      text.setColor(0xCCFFFFFF);
      text.setTextSize(24 * u);
      c.drawText(status, (w - text.measureText(status)) / 2f, by + bh + 50 * u, text);
    }

    // keep redrawing so the earphones sway
    postInvalidateDelayed(lit ? 16 : 33);
  }

  /**
   * White wired earphones plugged into the top edge: a long cord that coils into loop-de-loops
   * as it hangs down the side, then two ear cords twisted around each other, swaying.
   */
  private void drawEarphones(Canvas c, float bx, float by, float bw, float bh, float u) {
    float t = SystemClock.uptimeMillis() / 1000f;
    float sway = (float) Math.sin(t * 1.2) * 12 * u;
    float hop = bounce(u);
    float jx = bx + bw * 0.78f, jy = by;
    float topX = bx + bw + 120 * u, topY = by + 40 * u;      // where the cord starts hanging
    float sx = bx + bw + 150 * u + sway, sy = by + bh * 0.66f + hop * 0.55f; // splitter
    float lx = sx - 60 * u + sway * 1.4f, ly = by + bh - 40 * u + hop;
    float rx = sx + 70 * u + sway * 1.7f, ry = by + bh + 20 * u + hop * 1.15f;

    // main cord: over the top, then a prolate-trochoid drop (vertical travel with loops)
    path.reset();
    path.moveTo(jx, jy - 58 * u);
    path.cubicTo(jx, jy - 100 * u, topX - 10 * u, topY - 90 * u, topX, topY);
    int loops = 4, steps = 220;
    double span = loops * 2 * Math.PI;
    double a = (sy - topY) / span;          // downward travel per radian
    double b = a * 1.9;                     // loop radius: > a makes real loops
    for (int i = 1; i <= steps; i++) {
      double th = span * i / steps;
      double f = (double) i / steps;
      // y climbs back briefly on each turn (b > a), so the cord crosses itself: a real loop
      float x = (float) (topX + (sx - topX) * f + b * Math.sin(th) * (0.75 + 0.25 * f) + sway * f);
      float y = (float) (topY + a * th + b * (1 - Math.cos(th)) * 0.9);
      path.lineTo(x, y);
    }
    // the two ear cords, twisted around each other, one with a stray loop
    Path left = new Path(), right = new Path();
    left.moveTo(sx, sy);
    right.moveTo(sx, sy);
    int n = 120;
    for (int i = 1; i <= n; i++) {
      float f = (float) i / n;
      float ease = f * f * (3 - 2 * f);
      float twist = (float) Math.sin(f * Math.PI * 5) * 16 * u * (1 - f * 0.6f);
      float bxL = sx + (lx - sx) * ease, byL = sy + (ly - 52 * u - sy) * f;
      float bxR = sx + (rx - sx) * ease, byR = sy + (ry - 52 * u - sy) * f;
      left.lineTo(bxL + twist, byL);
      // a small loop part-way down the right cord
      double loop = (f > 0.35f && f < 0.6f) ? (f - 0.35) / 0.25 * 2 * Math.PI : 0;
      float lxo = (float) (Math.sin(loop) * 22 * u), lyo = (float) ((1 - Math.cos(loop)) * -14 * u);
      right.lineTo(bxR - twist + lxo, byR + lyo);
    }

    p.setShader(null);
    p.setStyle(Paint.Style.STROKE);
    p.setStrokeCap(Paint.Cap.ROUND);
    p.setStrokeJoin(Paint.Join.ROUND);
    c.save();
    c.translate(4 * u, 8 * u);
    p.setStrokeWidth(7 * u);
    p.setColor(0x40000000);
    c.drawPath(path, p); c.drawPath(left, p); c.drawPath(right, p);
    c.restore();
    // a thin grey edge under the white makes crossings readable
    p.setStrokeWidth(7.5f * u);
    p.setColor(0xFFB9BCC4);
    c.drawPath(path, p);
    p.setStrokeWidth(6.5f * u);
    c.drawPath(left, p);
    c.drawPath(right, p);
    p.setStrokeWidth(5.5f * u);
    p.setColor(0xFFF6F6F8);
    c.drawPath(path, p);
    p.setStrokeWidth(4.5f * u);
    c.drawPath(left, p);
    c.drawPath(right, p);
    p.setStyle(Paint.Style.FILL);

    // plug in the top edge
    p.setColor(0xFFE4E4E8);
    r.set(jx - 6 * u, jy - 60 * u, jx + 6 * u, jy - 36 * u);
    c.drawRoundRect(r, 5 * u, 5 * u, p);
    p.setColor(Color.BLACK); p.setShader(new LinearGradient(jx - 11 * u, 0, jx + 11 * u, 0, 0xFFFFFFFF, 0xFFCFCFD4, Shader.TileMode.CLAMP));
    r.set(jx - 11 * u, jy - 40 * u, jx + 11 * u, jy + 2 * u);
    c.drawRoundRect(r, 6 * u, 6 * u, p);
    p.setShader(null);
    p.setColor(0xFFB8B8BE);
    c.drawRect(jx - 7 * u, jy - 2 * u, jx + 7 * u, jy + 2 * u, p);

    // splitter bead
    p.setColor(Color.BLACK); p.setShader(new LinearGradient(sx - 8 * u, 0, sx + 8 * u, 0, 0xFFFFFFFF, 0xFFD0D0D6, Shader.TileMode.CLAMP));
    r.set(sx - 8 * u, sy - 16 * u, sx + 8 * u, sy + 12 * u);
    c.drawRoundRect(r, 8 * u, 8 * u, p);
    p.setShader(null);

    float tilt = hop / u * 0.35f; // the buds swing out a little as they jump
    drawBud(c, lx + (float) Math.sin(Math.PI * 5) * 16 * u * 0.4f, ly, u, -14 + (float) Math.sin(t * 1.2 + 0.5) * 7 + tilt);
    drawBud(c, rx, ry, u, 12 + (float) Math.sin(t * 1.2 + 1.4) * 7 - tilt);
  }

  /**
   * How far the earbuds are lifted right now (negative is up). Each beat, a jump in loudness over the
   * recent average, kicks a damped spring, so the buds hop and settle back. Still when nothing plays.
   */
  private float bounce(float u) {
    long now = SystemClock.uptimeMillis();
    float dt = lastFrame == 0 ? 0 : Math.min(0.05f, (now - lastFrame) / 1000f);
    lastFrame = now;
    AudioOut a = AudioOut.active;
    float lvl = a == null || !NowPlaying.playing ? 0 : a.levelNow();
    levelAvg += (lvl - levelAvg) * Math.min(1f, dt * 2.5f); // about 0.4 s of memory
    if (lvl > levelAvg * 1.3f + 0.02f && now - lastKick > 150) {
      bounceV -= Math.min(600f, 250f + 1200f * (lvl - levelAvg)) * u;
      lastKick = now;
    }
    float acc = -120f * bounceY - 9f * bounceV; // spring back, with damping
    bounceV += acc * dt;
    bounceY += bounceV * dt;
    bounceY = Math.max(-60 * u, Math.min(30 * u, bounceY));
    return bounceY;
  }

  /** One earbud: a stem rising to the cord and a round head, tilted by deg. */
  private void drawBud(Canvas c, float x, float y, float u, float deg) {
    c.save();
    c.rotate(deg, x, y - 52 * u);
    // shadow
    p.setColor(0x38000000);
    c.drawCircle(x + 5 * u, y + 10 * u, 30 * u, p);
    // stem
    p.setColor(Color.BLACK); p.setShader(new LinearGradient(x - 9 * u, 0, x + 9 * u, 0, 0xFFFFFFFF, 0xFFCDCDD3, Shader.TileMode.CLAMP));
    r.set(x - 9 * u, y - 56 * u, x + 9 * u, y - 8 * u);
    c.drawRoundRect(r, 9 * u, 9 * u, p);
    // head
    p.setColor(Color.BLACK); p.setShader(new RadialGradient(x - 10 * u, y - 10 * u, 40 * u, 0xFFFFFFFF, 0xFFC9C9D0, Shader.TileMode.CLAMP));
    c.drawCircle(x, y, 28 * u, p);
    p.setShader(null);
    // speaker grille
    p.setColor(0xFF9A9AA3);
    r.set(x - 13 * u, y - 5 * u, x + 13 * u, y + 9 * u);
    c.drawOval(r, p);
    p.setColor(0xFF6E6E77);
    for (int i = -2; i <= 2; i++) c.drawCircle(x + i * 4.5f * u, y + 2 * u, 1.3f * u, p);
    c.restore();
  }

  private void drawBackdrop(Canvas c, float w, float h, Bitmap art) {
    if (art != null) {
      if (art != blurSource) {
        blurSource = art;
        blurred = Bitmap.createScaledBitmap(art, 12, 12, true);
      }
      p.setShader(null);
      c.drawBitmap(blurred, null, new RectF(-w * 0.1f, -h * 0.3f, w * 1.1f, h * 1.3f), p);
      p.setColor(0xB0000000);
      c.drawRect(0, 0, w, h, p);
    } else {
      // midnight blue, so the red body and white earphones stand out
      p.setColor(Color.BLACK); p.setShader(new LinearGradient(0, 0, w, h, 0xFF16345A, 0xFF060D1A, Shader.TileMode.CLAMP));
      c.drawRect(0, 0, w, h, p);
      p.setColor(Color.BLACK); p.setShader(new RadialGradient(w * 0.5f, h * 0.42f, w * 0.45f, 0x553D7BC4, 0x003D7BC4, Shader.TileMode.CLAMP));
      c.drawRect(0, 0, w, h, p);
      p.setShader(null);
    }
  }

  private void drawIdle(Canvas c, float x, float y, float w, float h, float u) {
    drawSignal(c, x + w / 2f, y + 120 * u, u * 2.4f, true);
    text.setColor(Color.WHITE);
    text.setTextSize(30 * u);
    text.setFakeBoldText(true);
    String a = "Ready for AirPlay";
    c.drawText(a, x + (w - text.measureText(a)) / 2f, y + 200 * u, text);
    text.setFakeBoldText(false);
    text.setColor(0xFFB8BCC8);
    text.setTextSize(19 * u);
    String b = "On your iPhone: Control Center › AirPlay";
    String d = "› choose “" + ReceiverService.SPEAKER_NAME + "”";
    c.drawText(b, x + (w - text.measureText(b)) / 2f, y + 250 * u, text);
    c.drawText(d, x + (w - text.measureText(d)) / 2f, y + 280 * u, text);
  }

  private void drawFit(Canvas c, String s, float x, float y, float maxW, float size, float minSize) {
    text.setTextSize(size);
    while (text.measureText(s) > maxW && text.getTextSize() > minSize) text.setTextSize(text.getTextSize() - 1);
    if (text.measureText(s) > maxW) {
      while (s.length() > 1 && text.measureText(s + "…") > maxW) s = s.substring(0, s.length() - 1);
      s = s + "…";
    }
    c.drawText(s, x, y, text);
  }

  private void drawSignal(Canvas c, float x, float y, float u, boolean on) {
    p.setStyle(Paint.Style.STROKE);
    p.setStrokeWidth(2.5f * u);
    p.setStrokeCap(Paint.Cap.ROUND);
    p.setColor(on ? 0xFFE8E8EE : 0xFF6B7080);
    for (int i = 1; i <= 3; i++) {
      float rr = i * 6 * u;
      r.set(x - rr, y - rr, x + rr, y + rr);
      c.drawArc(r, 225, 90, false, p);
    }
    p.setStyle(Paint.Style.FILL);
    c.drawCircle(x, y, 2.5f * u, p);
  }

  private void drawNote(Canvas c, float x, float y, float u) {
    p.setColor(0xFF6E7383);
    c.drawCircle(x - 14 * u, y + 26 * u, 14 * u, p);
    c.drawCircle(x + 26 * u, y + 18 * u, 14 * u, p);
    r.set(x - 2 * u, y - 36 * u, x + 3 * u, y + 26 * u);
    c.drawRect(r, p);
    r.set(x + 38 * u, y - 44 * u, x + 43 * u, y + 18 * u);
    c.drawRect(r, p);
    path.reset();
    path.moveTo(x - 2 * u, y - 36 * u);
    path.lineTo(x + 43 * u, y - 44 * u);
    path.lineTo(x + 43 * u, y - 30 * u);
    path.lineTo(x - 2 * u, y - 22 * u);
    path.close();
    c.drawPath(path, p);
  }

  private void drawPlusMinus(Canvas c, float x, float y, float u, boolean plus, int color) {
    p.setColor(color);
    r.set(x - 13 * u, y - 2.5f * u, x + 13 * u, y + 2.5f * u);
    c.drawRoundRect(r, 2 * u, 2 * u, p);
    if (plus) {
      r.set(x - 2.5f * u, y - 13 * u, x + 2.5f * u, y + 13 * u);
      c.drawRoundRect(r, 2 * u, 2 * u, p);
    }
  }

  private void drawSkip(Canvas c, float x, float y, float u, boolean forward, int color) {
    p.setColor(color);
    float d = forward ? 1 : -1;
    for (int k = 0; k < 2; k++) {
      float ox = x + d * (k * 12 - 10) * u;
      path.reset();
      path.moveTo(ox, y - 11 * u);
      path.lineTo(ox + d * 14 * u, y);
      path.lineTo(ox, y + 11 * u);
      path.close();
      c.drawPath(path, p);
    }
    r.set(x + d * 18 * u - 2 * u, y - 11 * u, x + d * 18 * u + 2 * u, y + 11 * u);
    c.drawRect(r, p);
  }

  private void drawPlayPause(Canvas c, float x, float y, float u, boolean playing) {
    p.setColor(Color.WHITE);
    if (playing) {
      r.set(x - 14 * u, y - 18 * u, x - 4 * u, y + 18 * u);
      c.drawRoundRect(r, 2 * u, 2 * u, p);
      r.set(x + 4 * u, y - 18 * u, x + 14 * u, y + 18 * u);
      c.drawRoundRect(r, 2 * u, 2 * u, p);
    } else {
      path.reset();
      path.moveTo(x - 11 * u, y - 20 * u);
      path.lineTo(x + 20 * u, y);
      path.lineTo(x - 11 * u, y + 20 * u);
      path.close();
      c.drawPath(path, p);
    }
  }

  // ---------------------------------------------------------------- karaoke lyrics

  private static final int SUNG = 0xFFCDE495;
  static final int MATCHA = 0xFF93AC5F;

  /** Spots on the body clear of the screen and dial: x, y (design units from the body's corner) and size. */
  private static final float[][] CLOUDS = {
      {245, 26, 0.55f},   // top edge, between the stripe and the name
      {62, 492, 0.75f},   // under the screen, left
      {470, 500, 0.6f},   // under the screen, right
      {58, 600, 0.9f},    // beside the dial, left
      {505, 668, 0.8f},   // beside the dial, right
      {66, 800, 0.65f},   // lower left
      {492, 838, 0.95f},  // lower right
      {282, 884, 0.5f},   // under the dial
  };

  private void drawClouds(Canvas c, float bx, float by, float u) {
    for (float[] k : CLOUDS) drawCloud(c, bx + k[0] * u, by + k[1] * u, k[2] * u);
  }

  /** A small puffy cloud centred on (x, y): a flat base with three round puffs, s = scale. */
  private void drawCloud(Canvas c, float x, float y, float s) {
    p.setShader(null);
    // soft shadow so the cloud lifts off the green
    p.setColor(0x22000000);
    r.set(x - 34 * s, y - 2 * s, x + 34 * s, y + 16 * s);
    c.drawRoundRect(r, 9 * s, 9 * s, p);
    p.setColor(0xF2FFFFFF);
    r.set(x - 34 * s, y - 6 * s, x + 34 * s, y + 12 * s);
    c.drawRoundRect(r, 9 * s, 9 * s, p);
    c.drawCircle(x - 16 * s, y - 6 * s, 12 * s, p);
    c.drawCircle(x + 2 * s, y - 13 * s, 16 * s, p);
    c.drawCircle(x + 19 * s, y - 4 * s, 11 * s, p);
  }

  /** The lyrics column to the left of the player: the line being sung fills in yellow as it is sung. */
  private void drawLyrics(Canvas c, float x0, float x1, float top, float bottom, float u, int alpha) {
    float maxW = x1 - x0;
    float cy = top + (bottom - top) * 0.46f;
    // heading
    p.setShader(null);
    p.setColor(withAlpha(0xFFB7CB8C, alpha));
    c.drawRect(x0, top + 14 * u, x0 + 40 * u, top + 20 * u, p);
    text.setTextSize(20 * u);
    text.setColor(withAlpha(0x99FFFFFF, alpha));
    text.setLetterSpacing(0.25f);
    c.drawText("LYRICS", x0 + 56 * u, top + 25 * u, text);
    text.setLetterSpacing(0f);

    Lyrics.State st = Lyrics.state;
    if (st == Lyrics.State.LOADING) {
      int dots = (int) (SystemClock.uptimeMillis() / 400 % 4);
      message(c, "Finding lyrics" + "...".substring(0, dots), x0, cy, u, alpha);
    } else if (st == Lyrics.State.NONE) {
      message(c, "No lyrics found for this song", x0, cy, u, alpha);
    } else if (st == Lyrics.State.INSTRUMENTAL) {
      message(c, "\u266A  Instrumental", x0, cy, u, alpha);
    } else if (st == Lyrics.State.PLAIN) {
      drawPlain(c, x0, maxW, top + 70 * u, bottom - 70 * u, u, alpha);
    } else if (st == Lyrics.State.SYNCED) {
      drawSynced(c, x0, maxW, top + 60 * u, bottom - 60 * u, cy, u, alpha);
    }
    text.setTextSize(17 * u);
    text.setColor(withAlpha(0x66FFFFFF, alpha));
    c.drawText("Lyrics via LRCLIB", x0, bottom - 8 * u, text);
  }

  private void message(Canvas c, String m, float x, float y, float u, int alpha) {
    lyric.setTextSize(36 * u);
    lyric.setColor(withAlpha(0x8CFFFFFF, alpha));
    c.drawText(m, x, y, lyric);
  }

  private void drawSynced(Canvas c, float x0, float maxW, float top, float bottom, float cy, float u, int alpha) {
    java.util.List<Lyrics.Line> L = Lyrics.lines;
    double pos = NowPlaying.lyricsPosition() + 0.15; // light the line a touch early, like karaoke
    int idx = -1;
    for (int i = 0; i < L.size(); i++) { if (L.get(i).t <= pos) idx = i; else break; }

    float bigSize = 54 * u, smallSize = 36 * u, gap = 30 * u;
    // the lines moved up: start them lower and ease into place
    if (idx != lastIdx) {
      if (lastIdx >= -1 && idx == lastIdx + 1) {
        String prev = lastIdx >= 0 ? L.get(lastIdx).text : "";
        scroll += heightOf(prev, bigSize, maxW) / 2f + gap + heightOf(L.get(idx).text, bigSize, maxW) / 2f;
        scroll = Math.min(scroll, 400 * u);
      } else scroll = 0;
      lastIdx = idx;
    }
    scroll *= 0.80f;
    if (scroll < 0.5f) scroll = 0;

    c.save();
    c.clipRect(x0 - 10 * u, top, x0 + maxW + 10 * u, bottom);
    // the current line, centred on cy
    String cur = idx >= 0 ? L.get(idx).text : "";
    float curH = heightOf(cur, bigSize, maxW);
    float curTop = cy - curH / 2f + scroll;
    if (idx < 0 || cur.isEmpty()) {
      // intro or an instrumental break: dots that fill up until the next line
      double from = idx < 0 ? 0 : L.get(idx).t;
      double to = idx + 1 < L.size() ? L.get(idx + 1).t : from + 4;
      float f = (float) Math.max(0, Math.min(1, (pos - from) / Math.max(0.5, to - from)));
      for (int k = 0; k < 3; k++) {
        float fill = Math.max(0, Math.min(1, f * 3 - k));
        p.setColor(withAlpha(0x40FFFFFF, alpha));
        c.drawCircle(x0 + 14 * u + k * 44 * u, curTop + curH / 2f, 12 * u, p);
        p.setColor(withAlpha(SUNG, (int) (alpha * fill)));
        c.drawCircle(x0 + 14 * u + k * 44 * u, curTop + curH / 2f, 12 * u * (0.5f + 0.5f * fill), p);
      }
    } else {
      drawLine(c, L.get(idx), cur, x0, curTop, maxW, bigSize, sungChars(L, idx, pos), alpha);
    }
    // lines already sung, above
    float y = curTop - gap;
    for (int i = idx - 1; i >= 0 && y > top - 200 * u; i--) {
      String s = L.get(i).text.isEmpty() ? "\u266A" : L.get(i).text;
      float hgt = heightOf(s, smallSize, maxW);
      y -= hgt;
      drawPlainLine(c, s, x0, y, maxW, smallSize, withAlpha(0x73FFFFFF, alpha));
      y -= gap;
    }
    // lines still to come, below
    y = curTop + curH + gap;
    for (int i = idx + 1; i < L.size() && y < bottom + 50 * u; i++) {
      String s = L.get(i).text.isEmpty() ? "\u266A" : L.get(i).text;
      int a = i == idx + 1 ? 0xB3 : 0x66;
      drawPlainLine(c, s, x0, y, maxW, smallSize, withAlpha((a << 24) | 0xFFFFFF, alpha));
      y += heightOf(s, smallSize, maxW) + gap;
    }
    c.restore();
  }

  /** How many characters of the current line have been sung, with a fraction for the one in progress. */
  private static float sungChars(java.util.List<Lyrics.Line> L, int idx, double pos) {
    Lyrics.Line ln = L.get(idx);
    int len = ln.text.length();
    double next = idx + 1 < L.size() ? L.get(idx + 1).t : ln.t + 6;
    if (ln.wordT != null) {
      int k = 0;
      for (int i = 0; i < ln.wordT.length; i++) if (ln.wordT[i] <= pos) k = i;
      int a = ln.wordAt[k];
      int b = k + 1 < ln.wordAt.length ? ln.wordAt[k + 1] : len;
      double t0 = ln.wordT[k], t1 = k + 1 < ln.wordT.length ? ln.wordT[k + 1] : Math.min(next, t0 + 1.2);
      double f = Math.max(0, Math.min(1, (pos - t0) / Math.max(0.05, t1 - t0)));
      return (float) (a + (b - a) * f);
    }
    // line timing only: sweep at a singing pace, never slower than the gap to the next line
    double dur = Math.min(next - ln.t, Math.max(1.2, len * 0.075 + 0.6));
    double f = Math.max(0, Math.min(1, (pos - ln.t) / Math.max(0.2, dur)));
    return (float) (len * f);
  }

  private void drawLine(Canvas c, Lyrics.Line ln, String s, float x, float y, float maxW, float size, float sung, int alpha) {
    lyric.setTextSize(size);
    Paint.FontMetrics fm = lyric.getFontMetrics();
    float lh = size * 1.2f;
    int[][] rows = wrap(s, maxW);
    for (int r0 = 0; r0 < rows.length; r0++) {
      int a = rows[r0][0], b = rows[r0][1];
      String row = s.substring(a, b);
      float base = y + r0 * lh - fm.ascent;
      lyric.setColor(withAlpha(0x66FFFFFF, alpha));
      c.drawText(row, x, base, lyric);
      if (sung > a) {
        float done;
        if (sung >= b) done = lyric.measureText(row);
        else {
          int whole = (int) sung;
          float part = sung - whole;
          float w0 = lyric.measureText(s, a, whole);
          float w1 = whole < b ? lyric.measureText(s, a, whole + 1) : w0;
          done = w0 + (w1 - w0) * part;
        }
        c.save();
        c.clipRect(x - 4, base + fm.ascent - 4, x + done, base + fm.descent + 4);
        lyric.setColor(withAlpha(SUNG, alpha));
        lyric.setShadowLayer(18 * size / 54f, 0, 0, withAlpha(0x998FC24F, alpha));
        c.drawText(row, x, base, lyric);
        lyric.clearShadowLayer();
        c.restore();
      }
    }
  }

  private void drawPlainLine(Canvas c, String s, float x, float y, float maxW, float size, int color) {
    lyric.setTextSize(size);
    lyric.setColor(color);
    Paint.FontMetrics fm = lyric.getFontMetrics();
    int[][] rows = wrap(s, maxW);
    for (int i = 0; i < rows.length; i++)
      c.drawText(s, rows[i][0], rows[i][1], x, y + i * size * 1.2f - fm.ascent, lyric);
  }

  /** Lyrics without timings: scroll through them in step with the song. */
  private void drawPlain(Canvas c, float x0, float maxW, float top, float bottom, float u, int alpha) {
    String[] ls = Lyrics.plain.split("\n");
    float size = 34 * u, lh = size * 1.2f, gap = 14 * u;
    float total = 0;
    for (String l : ls) total += (l.trim().isEmpty() ? lh * 0.6f : heightOf(l, size, maxW)) + gap;
    double[] pos = NowPlaying.position();
    float f = pos[1] > 0 ? (float) (pos[0] / pos[1]) : 0;
    float y = top - Math.max(0, total - (bottom - top) * 0.5f) * f;
    c.save();
    c.clipRect(x0 - 10 * u, top, x0 + maxW + 10 * u, bottom);
    for (String l : ls) {
      if (l.trim().isEmpty()) { y += lh * 0.6f + gap; continue; }
      drawPlainLine(c, l, x0, y, maxW, size, withAlpha(0xB3FFFFFF, alpha));
      y += heightOf(l, size, maxW) + gap;
    }
    c.restore();
    text.setTextSize(18 * u);
    text.setColor(withAlpha(0x80FFFFFF, alpha));
    c.drawText("Not time-synced for this song", x0 + 170 * u, top - 45 * u, text);
  }

  private float heightOf(String s, float size, float maxW) {
    lyric.setTextSize(size);
    return wrap(s.isEmpty() ? " " : s, maxW).length * size * 1.2f;
  }

  /** Word-wraps s into rows that fit maxW with the lyric paint's current size: [start, end) pairs. */
  private int[][] wrap(String s, float maxW) {
    java.util.ArrayList<int[]> rows = new java.util.ArrayList<>();
    int start = 0, n = s.length();
    while (start < n) {
      int fit = lyric.breakText(s, start, n, true, maxW, null);
      int end = start + Math.max(1, fit);
      if (end < n) {
        int sp = s.lastIndexOf(' ', end);
        if (sp > start) end = sp;
      }
      rows.add(new int[] {start, end});
      start = end;
      while (start < n && s.charAt(start) == ' ') start++;
    }
    if (rows.isEmpty()) rows.add(new int[] {0, 0});
    return rows.toArray(new int[0][]);
  }

  private static int withAlpha(int color, int alpha) {
    int a = ((color >>> 24) * alpha) / 255;
    return (a << 24) | (color & 0xFFFFFF);
  }

  private static String time(double s) {
    int t = (int) Math.max(0, s);
    return (t / 60) + ":" + String.format("%02d", t % 60);
  }
}
