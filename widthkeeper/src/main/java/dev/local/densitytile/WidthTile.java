package dev.local.densitytile;
import android.service.quicksettings.*;
import android.content.Intent;
import android.app.PendingIntent;
import android.widget.Toast;
public class WidthTile extends TileService {
    @Override public void onStartListening(){super.onStartListening();Tile t=getQsTile();if(t==null)return;t.setState(Density.granted(this)?Tile.STATE_ACTIVE:Tile.STATE_INACTIVE);t.setLabel("Apply width");try{t.setSubtitle((Density.inner()?"Inner ":"Cover ")+Density.prefs(this).getInt(Density.inner()?"inner":"cover",Density.inner()?732:371)+" dp");}catch(Exception e){t.setSubtitle("Open Width Keeper");}t.updateTile();}
    @Override public void onClick(){super.onClick();unlockAndRun(()->{if(!Density.granted(this)){Intent i=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);startActivityAndCollapse(PendingIntent.getActivity(this,0,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));return;}try{Toast.makeText(this,Density.apply(this,"Quick Settings"),Toast.LENGTH_SHORT).show();}catch(Exception e){Density.error(this,e);Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();}onStartListening();});}
}
