package tv.pitwall.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import java.security.SecureRandom;

/** Keeps the AirPlay speaker running and visible to phones, and opens the player when one connects. */
public final class ReceiverService extends Service implements RaopServer.Listener {
  private static final String TAG = "PitWallService";
  static final String SPEAKER_NAME = "MatchaCloud";
  static volatile Dacp dacp;

  private RaopServer raop;
  private NsdManager nsd;
  private NsdManager.RegistrationListener registration;
  private WifiManager.MulticastLock multicast;
  private WifiManager.WifiLock wifiLock;
  private MiniCard card;

  static void start(Context c) {
    Intent i = new Intent(c, ReceiverService.class);
    if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
    else c.startService(i);
  }

  @Override public void onCreate() {
    super.onCreate();
    foreground();
    WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
    multicast = wm.createMulticastLock("PitWallMdns");
    multicast.setReferenceCounted(false);
    multicast.acquire();
    wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "PitWallAudio");
    wifiLock.setReferenceCounted(false);
    wifiLock.acquire();
    byte[] mac = mac();
    try {
      dacp = new Dacp(this);
      raop = new RaopServer(mac, this, dacp);
      int port = raop.start(5000);
      advertise(mac, port);
      Log.i(TAG, "AirPlay speaker '" + SPEAKER_NAME + "' on port " + port);
      card = new MiniCard(this); // now-playing card over the home screen
      card.start();
    } catch (Exception e) {
      Log.e(TAG, "could not start", e);
    }
  }

  @Override public int onStartCommand(Intent intent, int flags, int startId) { return START_STICKY; }

  @Override public IBinder onBind(Intent intent) { return null; }

  @Override public void onDestroy() {
    if (registration != null) try { nsd.unregisterService(registration); } catch (Exception ignored) { }
    if (card != null) card.stop();
    if (raop != null) raop.stop();
    if (multicast != null) multicast.release();
    if (wifiLock != null) wifiLock.release();
    super.onDestroy();
  }

  @SuppressWarnings("deprecation")
  @Override public void onSessionStarted() {
    // wake the TV and dismiss the screensaver so the player is actually on screen
    android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
    android.os.PowerManager.WakeLock wl = pm.newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK
        | android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "PitWall:wake");
    wl.acquire(3000);
    Intent i = new Intent(this, PlayerActivity.class);
    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
    startActivity(i);
  }

  @Override public void onSessionEnded() { /* the player screen notices and closes itself */ }

  private void advertise(byte[] mac, int port) {
    nsd = (NsdManager) getSystemService(Context.NSD_SERVICE);
    NsdServiceInfo info = new NsdServiceInfo();
    info.setServiceName(hex(mac) + "@" + SPEAKER_NAME);
    info.setServiceType("_raop._tcp");
    info.setPort(port);
    String[][] txt = {
      {"txtvers", "1"}, {"ch", "2"}, {"cn", "0,1"}, {"et", "0,1"}, {"ek", "1"}, {"md", "0,1,2"},
      {"pw", "false"}, {"sr", "44100"}, {"ss", "16"}, {"tp", "UDP"}, {"vn", "65537"}, {"vs", "105.1"},
      {"am", "PitWallPocket"}, {"sf", "0x4"}, {"da", "true"}, {"sv", "false"},
    };
    for (String[] kv : txt) info.setAttribute(kv[0], kv[1]);
    registration = new NsdManager.RegistrationListener() {
      @Override public void onServiceRegistered(NsdServiceInfo s) { Log.i(TAG, "advertised as " + s.getServiceName()); }
      @Override public void onRegistrationFailed(NsdServiceInfo s, int e) { Log.e(TAG, "advertise failed " + e); }
      @Override public void onServiceUnregistered(NsdServiceInfo s) { }
      @Override public void onUnregistrationFailed(NsdServiceInfo s, int e) { }
    };
    nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, registration);
  }

  /** A stable made-up hardware address for the speaker's name, kept across restarts. */
  private byte[] mac() {
    SharedPreferences p = getSharedPreferences("speaker", MODE_PRIVATE);
    String s = p.getString("mac", null);
    if (s == null) {
      byte[] b = new byte[6];
      new SecureRandom().nextBytes(b);
      b[0] = (byte) ((b[0] & 0xfc) | 0x02); // locally administered, unicast
      s = hex(b);
      p.edit().putString("mac", s).apply();
    }
    byte[] b = new byte[6];
    for (int i = 0; i < 6; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
    return b;
  }

  private static String hex(byte[] b) {
    StringBuilder sb = new StringBuilder();
    for (byte x : b) sb.append(String.format("%02X", x));
    return sb.toString();
  }

  private void foreground() {
    Notification.Builder nb;
    if (Build.VERSION.SDK_INT >= 26) {
      NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
      nm.createNotificationChannel(new NotificationChannel("speaker", "AirPlay speaker", NotificationManager.IMPORTANCE_MIN));
      nb = new Notification.Builder(this, "speaker");
    } else {
      nb = new Notification.Builder(this);
    }
    Notification n = nb.setContentTitle("Matcha Cloud").setContentText("AirPlay speaker is on")
        .setSmallIcon(android.R.drawable.ic_media_play).build();
    startForeground(1, n);
  }
}
