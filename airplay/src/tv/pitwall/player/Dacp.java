package tv.pitwall.player;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.util.Log;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;

/**
 * Sends play/pause, next, previous and volume back to the phone over DACP, the remote-control
 * channel an AirPlay sender opens for its receiver.
 */
final class Dacp {
  private static final String TAG = "PitWallDacp";
  private final NsdManager nsd;
  private volatile String dacpId, activeRemote;
  private volatile InetAddress host;
  private volatile int port;
  private NsdManager.DiscoveryListener discovery;

  Dacp(Context c) { nsd = (NsdManager) c.getSystemService(Context.NSD_SERVICE); }

  synchronized void setRemote(String id, String remote, InetAddress phone) {
    if (id.equals(dacpId) && remote.equals(activeRemote)) return;
    dacpId = id;
    activeRemote = remote;
    host = phone;
    port = 0;
    findPort();
  }

  /** The phone advertises iTunes_Ctrl_<DACP-ID> over Bonjour; its port is what we need. */
  private void findPort() {
    if (discovery != null) {
      try { nsd.stopServiceDiscovery(discovery); } catch (Exception ignored) { }
      discovery = null;
    }
    final String want = "iTunes_Ctrl_" + dacpId;
    discovery = new NsdManager.DiscoveryListener() {
      @Override public void onServiceFound(NsdServiceInfo s) {
        if (!want.equalsIgnoreCase(s.getServiceName())) return;
        nsd.resolveService(s, new NsdManager.ResolveListener() {
          @Override public void onServiceResolved(NsdServiceInfo r) {
            host = r.getHost();
            port = r.getPort();
            Log.i(TAG, "remote control at " + host + ":" + port);
          }
          @Override public void onResolveFailed(NsdServiceInfo r, int e) { Log.w(TAG, "resolve failed " + e); }
        });
      }
      @Override public void onServiceLost(NsdServiceInfo s) { }
      @Override public void onDiscoveryStarted(String t) { }
      @Override public void onDiscoveryStopped(String t) { }
      @Override public void onStartDiscoveryFailed(String t, int e) { }
      @Override public void onStopDiscoveryFailed(String t, int e) { }
    };
    try {
      nsd.discoverServices("_dacp._tcp", NsdManager.PROTOCOL_DNS_SD, discovery);
    } catch (Exception e) {
      Log.w(TAG, "discover", e);
    }
  }

  boolean available() { return port > 0 && host != null && activeRemote != null; }

  /** playpause, nextitem, previtem, volumeup, volumedown */
  void send(final String command) {
    if (!available()) return;
    new Thread(() -> {
      try {
        URL u = new URL("http", host.getHostAddress(), port, "/ctrl-int/1/" + command);
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setRequestProperty("Active-Remote", activeRemote);
        c.setConnectTimeout(2000);
        c.setReadTimeout(2000);
        Log.i(TAG, command + " -> " + c.getResponseCode());
        c.disconnect();
      } catch (Exception e) {
        Log.w(TAG, command + ": " + e);
      }
    }, "PitWallDacpSend").start();
  }
}
