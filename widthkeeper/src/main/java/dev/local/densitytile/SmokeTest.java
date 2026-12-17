package dev.local.densitytile;
import android.app.*;
import android.os.Bundle;
public class SmokeTest extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();int original=-1;boolean passed=false;try{
        if(!Density.granted(getTargetContext()))throw new Exception("ADB permission missing");
        original=Density.current(); int desired=Density.target(getTargetContext());
        if(Density.toDpi(1140,371)!=491||Density.toDpi(2248,732)!=491)throw new Exception("Preset conversion failed");
        Density.set(original+1);Thread.sleep(900);if(Density.current()!=original+1)throw new Exception("Density write did not take effect");
        Density.set(original);Thread.sleep(900);if(Density.current()!=original)throw new Exception("Density restore failed");
        result.putString("result","PASS: permission, hidden API, density change, restore, cover/inner conversions. Original="+original+", target="+desired);passed=true;
    }catch(Exception e){result.putString("error",android.util.Log.getStackTraceString(e));}finally{if(original>0)try{Density.set(original);}catch(Exception e){passed=false;result.putString("restore_error",e.toString());}}
        finish(passed?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
}
