package tv.pitwall.player;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts the AirPlay speaker when the TV starts, so the iPhone always sees it. */
public final class BootReceiver extends BroadcastReceiver {
  @Override public void onReceive(Context c, Intent i) {
    ReceiverService.start(c);
  }
}
