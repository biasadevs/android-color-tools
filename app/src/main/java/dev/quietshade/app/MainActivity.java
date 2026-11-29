package dev.quietshade.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.service.quicksettings.TileService;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public final class MainActivity extends Activity {
    private QuietController controller;
    private TextView status;
    private Button toggle;
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { refresh(); }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        controller = new QuietController(this);
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(28), dp(24), dp(28));
        scroll.setBackgroundColor(Color.rgb(19, 25, 31));
        scroll.addView(content);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        setContentView(scroll);
        text(content, "QUIET SHADE", 14, Color.rgb(125, 218, 195));
        text(content, "A quieter phone.", 32, Color.WHITE);
        text(content, "Hide ordinary notifications from the shade, lock screen and status bar while Quiet Shade is on.", 17, Color.LTGRAY);
        status = text(content, "", 17, Color.rgb(125, 218, 195));
        toggle = button(content, "Turn on", v -> change());
        button(content, "Grant DND access", v -> openSettings(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
        button(content, "Add Quick Settings tile", v -> addTile());
        Switch moonIcon = new Switch(this);
        moonIcon.setText("Use moon icon in Quick Settings");
        moonIcon.setTextColor(Color.WHITE);
        moonIcon.setTextSize(16);
        moonIcon.setPadding(0, dp(18), 0, dp(18));
        moonIcon.setChecked(TileAppearance.usesMoon(this));
        moonIcon.setOnCheckedChangeListener((view, checked) -> {
            TileAppearance.preferences(this).edit().putBoolean(TileAppearance.MOON_ICON, checked).apply();
            TileService.requestListeningState(this, new ComponentName(this, QuietTileService.class));
        });
        content.addView(moonIcon);
        button(content, "Sound & DND settings", v -> openSettings(Settings.ACTION_SOUND_SETTINGS));
        button(content, "Copy diagnostics", v -> {
            try {
                getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Quiet Shade diagnostics", controller.diagnostics()));
                Toast.makeText(this, "Diagnostics copied", Toast.LENGTH_SHORT).show();
            } catch (RuntimeException e) { error(e); }
        });
        text(content, "Add the Quiet Shade tile using the pencil / Edit button in Quick Settings for a one-tap toggle.", 15, Color.LTGRAY);
        text(content, "Calls and message alerts are silenced. Alarms and media stay allowed. System-critical notifications, DND bypass exceptions and some ongoing items may remain visible.", 15, Color.LTGRAY);
        text(content, "Turning Quiet Shade off brings back notifications that have not been dismissed. Other Do Not Disturb modes may remain active.", 15, Color.LTGRAY);
        text(content, "Version 0.5 · No notification content access · No network permission", 14, Color.LTGRAY);
    }

    @Override public void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter("android.app.action.INTERRUPTION_FILTER_CHANGED");
        filter.addAction("android.app.action.NOTIFICATION_POLICY_CHANGED");
        filter.addAction("android.app.action.AUTOMATIC_ZEN_RULE_STATUS_CHANGED");
        filter.addAction("android.app.action.NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver, filter);
        refresh();
    }
    @Override public void onStop() { unregisterReceiver(receiver); super.onStop(); }
    @Override public void onResume() { super.onResume(); refresh(); }

    private void change() {
        if (!controller.hasAccess()) { openSettings(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS); return; }
        try {
            if (controller.isRequested()) controller.disable(); else controller.enable();
            refresh();
            // Re-query after Android has processed the rule condition.
            status.postDelayed(this::refresh, 500);
            TileService.requestListeningState(this, new ComponentName(this, QuietTileService.class));
        } catch (RuntimeException e) { error(e); refresh(); }
    }

    private void refresh() {
        if (status == null) return;
        try {
            boolean requested = controller.isRequested();
            String detail = !controller.hasAccess() ? "Setup: grant Do Not Disturb access."
                    : !requested ? "Off"
                    : Build.VERSION.SDK_INT < 35 ? "On"
                    : controller.isActive() ? "On · Notifications hidden"
                    : "Paused by Android · Turn off and on to resume";
            status.setText(detail);
            toggle.setText(requested ? "Turn off" : "Turn on");
        } catch (RuntimeException e) { status.setText("Could not read DND state: " + e.getMessage()); }
    }

    private void openSettings(String action) {
        try { startActivity(new Intent(action)); }
        catch (RuntimeException e) { error(new IllegalStateException("Open Settings manually and search for Do Not Disturb access / settings.")); }
    }
    private void addTile() {
        if (Build.VERSION.SDK_INT < 33) {
            new AlertDialog.Builder(this).setTitle("Add the tile")
                    .setMessage("Expand Quick Settings, tap the pencil or Edit button, and drag Quiet Shade into your active tiles.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        try {
            getSystemService(android.app.StatusBarManager.class).requestAddTileService(
                    new ComponentName(this, QuietTileService.class), "Quiet Shade",
                    TileAppearance.icon(this),
                    getMainExecutor(), result -> {
                        String message = result == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ? "Tile added"
                                : result == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ? "Tile is already in Quick Settings"
                                : "You can also add Quiet Shade using Quick Settings > Edit.";
                        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                    });
        } catch (RuntimeException e) {
            new AlertDialog.Builder(this).setTitle("Add the tile")
                    .setMessage("Expand Quick Settings, tap Edit, and drag Quiet Shade into your active tiles.")
                    .setPositiveButton("OK", null).show();
        }
    }
    private void error(RuntimeException e) { new AlertDialog.Builder(this).setTitle("Quiet Shade").setMessage(e.getMessage()).setPositiveButton("OK", null).show(); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private TextView text(LinearLayout parent, String value, int size, int color) {
        TextView view = new TextView(this); view.setText(value); view.setTextSize(size); view.setTextColor(color);
        view.setPadding(0, dp(10), 0, dp(14)); parent.addView(view); return view;
    }
    private Button button(LinearLayout parent, String label, View.OnClickListener listener) {
        Button b = new Button(this); b.setText(label); b.setAllCaps(false); b.setOnClickListener(listener);
        parent.addView(b, new LinearLayout.LayoutParams(-1, dp(58))); return b;
    }
}
