package dev.local.densitytile;
import android.app.*;
import android.content.*;
import android.hardware.display.DisplayManager;
import android.os.*;
public class FoldService extends Service implements DisplayManager.DisplayListener {
    final Handler handler=new Handler(Looper.getMainLooper());
    final Runnable apply=()->{if(Density.prefs(this).getBoolean("fold",false))try{if(Density.current()!=Density.target(this))Density.apply(this,"Fold automation");}catch(Exception e){Density.error(this,e);}};
    @Override public void onCreate(){super.onCreate();getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("fold","Fold automation",NotificationManager.IMPORTANCE_LOW));PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);startForeground(732,new Notification.Builder(this,"fold").setSmallIcon(R.drawable.ic_width).setContentTitle("Width Keeper").setContentText("Applies your preset when screens change").setContentIntent(open).setOngoing(true).build());getSystemService(DisplayManager.class).registerDisplayListener(this,handler);changed();}
    void changed(){handler.removeCallbacks(apply);handler.postDelayed(apply,900);}
    @Override public void onDisplayChanged(int id){if(id==0)changed();}
    @Override public void onDisplayAdded(int id){changed();}
    @Override public void onDisplayRemoved(int id){changed();}
    @Override public int onStartCommand(Intent i,int f,int s){if(!Density.prefs(this).getBoolean("fold",false)){stopSelf();return START_NOT_STICKY;}changed();return START_STICKY;}
    @Override public void onDestroy(){handler.removeCallbacksAndMessages(null);getSystemService(DisplayManager.class).unregisterDisplayListener(this);super.onDestroy();}
    @Override public IBinder onBind(Intent i){return null;}
}
