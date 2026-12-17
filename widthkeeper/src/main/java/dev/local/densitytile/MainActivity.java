package dev.local.densitytile;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.service.quicksettings.TileService;
import android.view.*;
import android.widget.*;

public class MainActivity extends Activity {
    TextView status; EditText cover,inner;
    final String grant="adb shell pm grant dev.local.densitytile android.permission.WRITE_SECURE_SETTINGS";
    int dp(int n) { return (int)(getResources().getDisplayMetrics().density*n); }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(16,22,27));
        getWindow().setNavigationBarColor(Color.rgb(16,22,27));
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true);
        LinearLayout body=new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL); body.setPadding(dp(24),dp(24),dp(24),dp(32)); body.setBackgroundColor(Color.rgb(16,22,27)); scroll.addView(body); setContentView(scroll);
        body.setOnApplyWindowInsetsListener((v,i)->{ android.graphics.Insets bars=i.getInsets(WindowInsets.Type.systemBars()); v.setPadding(dp(24),bars.top+dp(16),dp(24),bars.bottom+dp(24)); return i; });
        text(body,"Width Keeper",30,Color.WHITE);
        text(body,"Your preferred scale, one tap away.",16,0xff9eafb9);
        status=text(body,"",14,0xff8de1c0); status.setPadding(0,dp(20),0,dp(16));
        text(body,"SCREEN PRESETS",12,0xff9eafb9);
        cover=field(body,"Cover screen · smallest width (dp)",Density.prefs(this).getInt("cover",371));
        inner=field(body,"Inner screen · smallest width (dp)",Density.prefs(this).getInt("inner",732));
        text(body,"Higher dp makes content smaller. The active screen’s preset is used when you tap Apply or the Quick Settings tile. Width is rounded to a whole DPI, like Developer Options.",14,0xff9eafb9);
        button(body,"Save & apply to current screen",()->{ if(save()) run(()->Density.apply(this,"App")); });
        button(body,"Add Quick Settings tile",()->{
            if (android.os.Build.VERSION.SDK_INT>=33) getSystemService(StatusBarManager.class).requestAddTileService(new ComponentName(this,WidthTile.class),"Apply width",Icon.createWithResource(this,R.drawable.ic_width),getMainExecutor(),result->{});
            else new AlertDialog.Builder(this).setMessage("Edit Quick Settings and drag in Apply width.").setPositiveButton("OK",null).show();
        });
        Switch boot=new Switch(this); boot.setText("Restore after reboot"); boot.setPadding(0,dp(16),0,dp(16)); boot.setChecked(Density.prefs(this).getBoolean("boot",false)); body.addView(boot);
        boot.setOnCheckedChangeListener((b,on)->{
            if(on && !save()) { b.setChecked(false); return; }
            Density.prefs(this).edit().putBoolean("boot",on).apply();
            if(on) RestoreJob.schedule(this,0); else for(int n=0;n<3;n++) getSystemService(android.app.job.JobScheduler.class).cancel(RestoreJob.ID+n);
        });
        Switch fold=new Switch(this); fold.setText("Apply automatically when folding"); fold.setPadding(0,dp(12),0,dp(12)); fold.setChecked(Density.prefs(this).getBoolean("fold",false)); body.addView(fold);
        text(body,"Fold automation keeps a small service running with a notification. Allow background activity / auto-launch in ColorOS if needed. With it off, the tile still applies the right preset for the active screen.",14,0xff9eafb9);
        fold.setOnCheckedChangeListener((b,on)->{
            if(on && !save()) {b.setChecked(false); return;}
            Density.prefs(this).edit().putBoolean("fold",on).apply();
            if(on) {
                if(android.os.Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},1);
                startForegroundService(new Intent(this,FoldService.class));
            } else stopService(new Intent(this,FoldService.class));
        });
        button(body,"Restore system default…",()->new AlertDialog.Builder(this).setTitle("Restore system density?").setMessage("Automatic restore and fold automation will be switched off. Your saved widths are kept.").setNegativeButton("Cancel",null).setPositiveButton("Restore",(d,w)->{
            boot.setChecked(false); fold.setChecked(false); run(()->{Density.reset(this);return "System default restored";});
        }).show());
        text(body,"ONE-TIME ADB SETUP",12,0xff9eafb9);
        TextView command=text(body,grant,13,0xffd4dce2); command.setTextIsSelectable(true);
        button(body,"Copy ADB command",()->{getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("ADB grant",grant)); Toast.makeText(this,"Command copied",Toast.LENGTH_SHORT).show();});
        text(body,"No root. No network permission. Presets are stored only on this phone.",13,0xff9eafb9);
        refresh();
    }
    TextView text(LinearLayout b,String s,int sp,int color) {TextView t=new TextView(this);t.setText(s);t.setTextSize(sp);t.setTextColor(color);t.setPadding(0,dp(6),0,dp(6));b.addView(t);return t;}
    EditText field(LinearLayout b,String label,int value){text(b,label,15,0xffd4dce2);EditText e=new EditText(this);e.setSingleLine(true);e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);e.setText(""+value);e.setTextColor(Color.WHITE);b.addView(e,new LinearLayout.LayoutParams(-1,dp(52)));return e;}
    void button(LinearLayout b,String label,Runnable action){Button v=new Button(this);v.setText(label);v.setAllCaps(false);b.addView(v,new LinearLayout.LayoutParams(-1,-2));v.setOnClickListener(w->action.run());}
    boolean save(){try{if(!Density.granted(this))throw new Exception("Run the ADB grant first");int a=Integer.parseInt(cover.getText().toString()),b=Integer.parseInt(inner.getText().toString());if(a<320||a>800||b<480||b>1400)throw new Exception("Use 320–800 dp for cover and 480–1400 dp for inner");Density.toDpi(1140,a);Density.toDpi(2248,b);Density.prefs(this).edit().putInt("cover",a).putInt("inner",b).commit();return true;}catch(Exception e){Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();return false;}}
    interface Action {String execute() throws Exception;}
    void run(Action a){try{Toast.makeText(this,a.execute(),Toast.LENGTH_SHORT).show();}catch(Exception e){Density.error(this,e);Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();}getWindow().getDecorView().postDelayed(this::refresh,700);}
    void refresh(){try{status.setText((Density.granted(this)?"Permission ready":"ADB permission needed")+"\nActive: "+(Density.inner()?"inner":"cover")+" · "+Density.current()+" DPI\n"+Density.prefs(this).getString("last","Ready to apply your saved widths"));}catch(Exception e){status.setText("Display access: "+e.getMessage());}}
    @Override protected void onResume(){super.onResume();if(status!=null)refresh();}
    @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);getWindow().getDecorView().postDelayed(this::refresh,500);}
}
