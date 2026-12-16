package tv.pitwall.player;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

/** The full-screen player. Opens when a phone starts playing and closes a few seconds after it stops. */
public final class PlayerActivity extends Activity {
  private PlayerView view;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private int seen = -1;
  private long disconnectedAt;
  private boolean everConnected;

  private final Runnable tick = new Runnable() {
    @Override public void run() {
      boolean connected, away;
      long awaySince;
      int v;
      synchronized (NowPlaying.class) {
        connected = NowPlaying.connected; v = NowPlaying.version;
        away = NowPlaying.away; awaySince = NowPlaying.awaySince;
      }
      if (connected && away) {
        // paused on the phone: keep the song up, and give up after 10 minutes
        everConnected = true;
        disconnectedAt = 0;
        view.setStatus("Paused on your iPhone");
        if (android.os.SystemClock.elapsedRealtime() - awaySince > 10 * 60 * 1000) {
          NowPlaying.clear();
          NowPlaying.setConnected(false, null);
          finish();
          return;
        }
      } else if (connected) {
        everConnected = true;
        disconnectedAt = 0;
        if (!"Lyrics on".equals(view.status()) && !"Lyrics off".equals(view.status())) view.setStatus("");
      } else if (everConnected) {
        if (disconnectedAt == 0) disconnectedAt = System.currentTimeMillis();
        view.setStatus("Disconnected");
        if (System.currentTimeMillis() - disconnectedAt > 4000) { finish(); return; }
      }
      if (v != seen) { seen = v; view.invalidate(); }
      handler.postDelayed(this, 200);
    }
  };

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
    view = new PlayerView(this);
    view.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    setContentView(view);
    ReceiverService.start(this);
  }

  @Override protected void onResume() {
    super.onResume();
    synchronized (NowPlaying.class) { everConnected = NowPlaying.connected; }
    disconnectedAt = 0;
    handler.post(tick);
  }

  @Override protected void onPause() {
    handler.removeCallbacks(tick);
    super.onPause();
  }

  @Override public boolean onKeyDown(int code, KeyEvent e) {
    if (code == KeyEvent.KEYCODE_MENU) {
      if (e.getRepeatCount() == 0) view.toggleLyrics();
      return true;
    }
    Dacp d = ReceiverService.dacp;
    String cmd = null;
    int part = PlayerView.NONE;
    switch (code) {
      case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
      case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: case KeyEvent.KEYCODE_MEDIA_PLAY: case KeyEvent.KEYCODE_MEDIA_PAUSE:
        cmd = "playpause"; part = PlayerView.CENTER; break;
      case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_MEDIA_NEXT: case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
        cmd = "nextitem"; part = PlayerView.RIGHT; break;
      case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_MEDIA_PREVIOUS: case KeyEvent.KEYCODE_MEDIA_REWIND:
        cmd = "previtem"; part = PlayerView.LEFT; break;
      case KeyEvent.KEYCODE_DPAD_UP:
        cmd = "volumeup"; part = PlayerView.UP; break;
      case KeyEvent.KEYCODE_DPAD_DOWN:
        cmd = "volumedown"; part = PlayerView.DOWN; break;
      default:
        return super.onKeyDown(code, e);
    }
    view.flash(part);
    // holding a button repeats: skip and play/pause act once, volume steps about 6 times a second
    int rep = e.getRepeatCount();
    if (rep > 0 && (part != PlayerView.UP && part != PlayerView.DOWN || rep % 3 != 0)) return true;
    if (d != null && d.available()) d.send(cmd);
    else view.setStatus("Use your iPhone to control playback");
    return true;
  }
}
