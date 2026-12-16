package tv.pitwall.player;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * A small now-playing card in the top-right corner, shown only while a home screen is in front and
 * a song is loaded. It is an overlay window that never takes focus, so the remote keeps driving
 * the home screen underneath.
 *
 * Needs two app-ops granted over ADB (a TV has no settings screen for them):
 *   appops set tv.pitwall.player SYSTEM_ALERT_WINDOW allow   (draw over other apps)
 *   appops set tv.pitwall.player GET_USAGE_STATS allow       (see which app is in front)
 * Without them the card simply never appears.
 */
final class MiniCard {
  private static final String TAG = "PitWallCard";
  private static final String[] HOMES = {"tv.dumbtv.home", "com.amazon.tv.launcher"};
  private static final long AWAY_LIMIT_MS = 10 * 60 * 1000; // same as the player's paused timeout
  private static final long LOOKBACK_MS = 2 * 60 * 1000;

  private final Context ctx;
  private final WindowManager wm;
  private final UsageStatsManager usage;
  private final Handler h = new Handler(Looper.getMainLooper());
  private CardView view;
  private String front = "";
  private long queriedTo;
  private boolean running;
  private String why = ""; // last reason the card is or isn't up, logged when it changes

  MiniCard(Context c) {
    ctx = c;
    wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
    usage = (UsageStatsManager) c.getSystemService(Context.USAGE_STATS_SERVICE);
  }

  void start() {
    if (running) return;
    running = true;
    queriedTo = System.currentTimeMillis() - 6 * 3600 * 1000L; // find whatever is in front now
    h.post(tick);
  }

  void stop() {
    running = false;
    h.removeCallbacks(tick);
    hide();
  }

  private final Runnable tick = new Runnable() {
    @Override public void run() {
      if (!running) return;
      updateFront();
      boolean song = songLoaded(), home = isHome(front);
      boolean want = song && home;
      String now = "song=" + song + " front=" + front + " overlay=" + canOverlay();
      if (!now.equals(why)) { why = now; Log.i(TAG, now); }
      if (want && view == null) show();
      else if (!want && view != null) hide();
      h.postDelayed(this, view != null ? 400 : 800);
    }
  };

  private static boolean songLoaded() {
    synchronized (NowPlaying.class) {
      if (!NowPlaying.connected || NowPlaying.title.isEmpty()) return false;
      return !NowPlaying.away || SystemClock.elapsedRealtime() - NowPlaying.awaySince < AWAY_LIMIT_MS;
    }
  }

  private static boolean isHome(String pkg) {
    for (String s : HOMES) if (s.equals(pkg)) return true;
    return false;
  }

  /**
   * Newest app to come to the front. Fire OS stamps an event with when it happened but records it
   * a little later, so asking only for events after the previous look can skip one for good.
   * Instead, look back over the last two minutes each time and take the newest.
   */
  @SuppressWarnings("deprecation")
  private void updateFront() {
    if (usage == null) return;
    long now = System.currentTimeMillis();
    try {
      UsageEvents ev = usage.queryEvents(Math.min(queriedTo, now - LOOKBACK_MS), now + 1000);
      UsageEvents.Event e = new UsageEvents.Event();
      long newest = -1;
      String pkg = null;
      while (ev != null && ev.hasNextEvent()) {
        ev.getNextEvent(e);
        if (e.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND && e.getTimeStamp() >= newest) {
          newest = e.getTimeStamp();
          pkg = e.getPackageName();
        }
      }
      if (pkg != null) front = pkg; // nothing in the window: whatever was in front still is
      queriedTo = now - LOOKBACK_MS;
    } catch (Exception e) {
      Log.w(TAG, "usage events: " + e);
    }
  }

  private boolean canOverlay() {
    return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx);
  }

  @SuppressWarnings("deprecation")
  private void show() {
    if (!canOverlay()) return;
    float u = ctx.getResources().getDisplayMetrics().heightPixels / 1080f;
    WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
        Math.round(600 * u), Math.round(156 * u),
        Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            : WindowManager.LayoutParams.TYPE_PHONE,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT);
    lp.gravity = Gravity.TOP | Gravity.END;
    lp.x = Math.round(48 * u);
    lp.y = Math.round(240 * u); // below dumbtv home's Options and Settings links
    view = new CardView(ctx, u);
    try {
      wm.addView(view, lp);
      Log.i(TAG, "shown over " + front);
    } catch (Exception e) {
      Log.w(TAG, "can't show the card: " + e);
      view = null;
    }
  }

  private void hide() {
    if (view == null) return;
    try { wm.removeView(view); } catch (Exception ignored) { }
    view = null;
    Log.i(TAG, "hidden");
  }

  /** The card itself: art, title, artist, progress, and level bars that move with the music. */
  private static final class CardView extends View {
    private final float u;
    private final long born = SystemClock.uptimeMillis();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint art = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint label = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint title = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint artist = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path clip = new Path();
    private final float[] bars = new float[4];

    CardView(Context c, float u) {
      super(c);
      this.u = u;
      label.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
      label.setTextSize(15 * u);
      label.setLetterSpacing(0.14f);
      title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
      title.setTextSize(27 * u);
      title.setColor(0xFFFFFFFF);
      artist.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
      artist.setTextSize(21 * u);
      artist.setColor(0xFFB9C4D2);
    }

    @Override protected void onDraw(Canvas c) {
      float w = getWidth(), hgt = getHeight();
      // slide in from the right over a quarter second
      float t = Math.min(1f, (SystemClock.uptimeMillis() - born) / 260f);
      float ease = 1 - (1 - t) * (1 - t) * (1 - t);
      c.save();
      c.translate((1 - ease) * w * 0.35f, 0);
      int alpha = Math.round(255 * ease);

      String ti, ar;
      Bitmap bmp;
      boolean playing, away;
      synchronized (NowPlaying.class) {
        ti = NowPlaying.title; ar = NowPlaying.artist; bmp = NowPlaying.artwork;
        playing = NowPlaying.playing; away = NowPlaying.away;
      }
      double[] pos = NowPlaying.position();

      // card
      float rad = 26 * u;
      r.set(0, 0, w, hgt);
      fill.setColor(0xFF0D1B2E); fill.setAlpha(Math.round(255 * ease));
      c.drawRoundRect(r, rad, rad, fill);
      fill.setStyle(Paint.Style.STROKE); fill.setStrokeWidth(2 * u);
      fill.setColor(PlayerView.MATCHA); fill.setAlpha(Math.round(150 * ease));
      r.inset(u, u);
      c.drawRoundRect(r, rad, rad, fill);
      fill.setStyle(Paint.Style.FILL);

      // artwork, or a matcha square with a cloud
      float pad = 20 * u, side = hgt - 2 * pad;
      r.set(pad, pad, pad + side, pad + side);
      clip.reset(); clip.addRoundRect(r, 14 * u, 14 * u, Path.Direction.CW);
      c.save();
      c.clipPath(clip);
      if (bmp != null && !bmp.isRecycled()) {
        art.setAlpha(alpha);
        c.drawBitmap(bmp, null, r, art);
      } else {
        fill.setColor(PlayerView.MATCHA); fill.setAlpha(alpha);
        c.drawRect(r, fill);
        cloud(c, r.centerX(), r.centerY() + 4 * u, side * 0.26f, alpha);
      }
      c.restore();

      // text column
      float x = pad + side + 22 * u, right = w - pad, col = right - x;
      boolean paused = away || !playing;
      label.setColor(paused ? 0xFFB9C4D2 : 0xFFCDE495); label.setAlpha(alpha);
      c.drawText(paused ? "PAUSED" : "NOW PLAYING", x, pad + 15 * u, label);
      title.setAlpha(alpha); artist.setAlpha(alpha);
      c.drawText(TextUtils.ellipsize(ti, title, col, TextUtils.TruncateAt.END).toString(), x, pad + 52 * u, title);
      if (!ar.isEmpty())
        c.drawText(TextUtils.ellipsize(ar, artist, col, TextUtils.TruncateAt.END).toString(), x, pad + 82 * u, artist);

      // progress
      float by = hgt - pad - 5 * u;
      r.set(x, by, right, by + 5 * u);
      fill.setColor(0x33FFFFFF); fill.setAlpha(Math.round(0x33 * ease));
      c.drawRoundRect(r, 3 * u, 3 * u, fill);
      if (pos[1] > 0) {
        r.right = x + (float) (col * Math.min(1, pos[0] / pos[1]));
        fill.setColor(PlayerView.MATCHA); fill.setAlpha(alpha);
        c.drawRoundRect(r, 3 * u, 3 * u, fill);
      }

      // level bars, top right, moving with the sound actually coming out of the TV
      AudioOut a = AudioOut.active;
      float lvl = paused || a == null ? 0 : Math.min(1f, a.levelNow() * 2.2f);
      float now = SystemClock.uptimeMillis() / 1000f;
      float bw = 5 * u, gap = 4 * u, bx = right - 4 * (bw + gap) + gap, base = pad + 16 * u;
      fill.setColor(0xFFCDE495); fill.setAlpha(alpha);
      for (int i = 0; i < 4; i++) {
        float wobble = 0.55f + 0.45f * (float) Math.sin(now * (7 + i * 2.3) + i * 1.7);
        float target = 0.18f + 0.82f * lvl * wobble;
        bars[i] += (target - bars[i]) * 0.35f;
        float bh = 16 * u * Math.max(0.18f, bars[i]);
        r.set(bx + i * (bw + gap), base - bh, bx + i * (bw + gap) + bw, base);
        c.drawRoundRect(r, 2 * u, 2 * u, fill);
      }

      c.restore();
      postInvalidateOnAnimation();
    }

    private void cloud(Canvas c, float cx, float cy, float s, int alpha) {
      fill.setColor(0xFFFFFFFF); fill.setAlpha(alpha);
      c.drawCircle(cx - s * 0.55f, cy + s * 0.1f, s * 0.42f, fill);
      c.drawCircle(cx, cy - s * 0.18f, s * 0.58f, fill);
      c.drawCircle(cx + s * 0.6f, cy + s * 0.12f, s * 0.4f, fill);
      r.set(cx - s * 0.95f, cy + s * 0.05f, cx + s * 1.0f, cy + s * 0.52f);
      c.drawRoundRect(r, s * 0.24f, s * 0.24f, fill);
    }
  }
}
