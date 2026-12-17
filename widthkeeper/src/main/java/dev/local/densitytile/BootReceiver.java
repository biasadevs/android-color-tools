package dev.local.densitytile;
import android.content.*;
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent i){if(!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())&&!Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction()))return;if(Density.prefs(c).getBoolean("boot",false))RestoreJob.schedule(c,0);if(Density.prefs(c).getBoolean("fold",false))try{c.startForegroundService(new Intent(c,FoldService.class));}catch(Exception e){Density.error(c,e);}}
}
