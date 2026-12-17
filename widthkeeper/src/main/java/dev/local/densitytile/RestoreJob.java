package dev.local.densitytile;
import android.app.job.*;
import android.content.*;
import android.os.PersistableBundle;
public class RestoreJob extends JobService {
    static final int ID=371;
    static void schedule(Context c,int attempt){PersistableBundle x=new PersistableBundle();x.putInt("attempt",attempt);c.getSystemService(JobScheduler.class).schedule(new JobInfo.Builder(ID+attempt,new ComponentName(c,RestoreJob.class)).setMinimumLatency(attempt==0?5000:30000).setOverrideDeadline(attempt==0?20000:60000).setExtras(x).build());}
    @Override public boolean onStartJob(JobParameters p){int a=p.getExtras().getInt("attempt");if(Density.prefs(this).getBoolean("boot",false)){try{Density.apply(this,"Boot restore "+(a+1));}catch(Exception e){Density.error(this,e);}if(a<2)schedule(this,a+1);}return false;}
    @Override public boolean onStopJob(JobParameters p){return true;}
}
