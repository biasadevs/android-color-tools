package dev.quietshade.app;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

public final class QuietTileService extends TileService implements SharedPreferences.OnSharedPreferenceChangeListener {
    private boolean listening;
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { updateTile(); }
    };
    @Override public void onCreate() {
        super.onCreate();
        TileAppearance.preferences(this).registerOnSharedPreferenceChangeListener(this);
    }
    @Override public void onDestroy() {
        TileAppearance.preferences(this).unregisterOnSharedPreferenceChangeListener(this);
        super.onDestroy();
    }
    @Override public void onSharedPreferenceChanged(SharedPreferences preferences, String key) {
        if (TileAppearance.MOON_ICON.equals(key)) updateTile();
    }
    @Override public void onStartListening() {
        super.onStartListening();
        if (!listening) {
            IntentFilter filter = new IntentFilter("android.app.action.INTERRUPTION_FILTER_CHANGED");
            filter.addAction("android.app.action.AUTOMATIC_ZEN_RULE_STATUS_CHANGED");
            filter.addAction("android.app.action.NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED");
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(receiver, filter);
            listening = true;
        }
        updateTile();
    }
    @Override public void onStopListening() {
        if (listening) { unregisterReceiver(receiver); listening = false; }
        super.onStopListening();
    }
    @Override public void onClick() {
        super.onClick();
        if (isLocked()) { unlockAndRun(this::toggle); return; }
        toggle();
    }
    private void toggle() {
        QuietController controller = new QuietController(this);
        try {
            if (!controller.hasAccess()) { openApp(); return; }
            if (controller.isRequested()) controller.disable(); else controller.enable();
            updateTile();
            new android.os.Handler(getMainLooper()).postDelayed(this::updateTile, 500);
        } catch (RuntimeException e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
            openApp();
        }
    }
    private void updateTile() {
        Tile tile = getQsTile(); if (tile == null) return;
        try {
            QuietController controller = new QuietController(this);
            boolean active = controller.isActive();
            String subtitle = !controller.hasAccess() ? "Setup required" : active ? "On" : "Off";
            tile.setLabel("Quiet Shade");
            tile.setIcon(TileAppearance.icon(this));
            tile.setState(active ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            tile.setSubtitle(subtitle);
            tile.setContentDescription("Quiet Shade, " + subtitle);
        } catch (RuntimeException e) { tile.setState(Tile.STATE_UNAVAILABLE); }
        tile.updateTile();
    }
    private void openApp() {
        Intent intent = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        } else { startActivityAndCollapse(intent); }
    }
}
