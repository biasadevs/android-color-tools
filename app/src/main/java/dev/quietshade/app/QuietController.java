package dev.quietshade.app;

import android.app.AutomaticZenRule;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.service.notification.Condition;
import android.service.notification.ZenPolicy;
import java.util.Map;

/** Uses only public APIs; never dismisses, reads, or stores notification content. */
public final class QuietController {
    private final Context context;
    private final NotificationManager manager;
    private final Uri conditionId;
    private final SharedPreferences preferences;

    public QuietController(Context context) {
        this.context = context.getApplicationContext();
        manager = context.getSystemService(NotificationManager.class);
        preferences = this.context.getSharedPreferences("quiet-shade", Context.MODE_PRIVATE);
        conditionId = new Uri.Builder().scheme("condition")
                .authority(context.getPackageName()).appendPath("quiet-shade").build();
    }

    public boolean hasAccess() { return manager.isNotificationPolicyAccessGranted(); }

    private boolean isOurs(AutomaticZenRule rule) {
        return conditionId.equals(rule.getConditionId());
    }

    public String ruleId() {
        if (!hasAccess()) return null;
        String saved = preferences.getString("rule-id", null);
        if (saved != null && manager.getAutomaticZenRule(saved) != null) return saved;
        for (Map.Entry<String, AutomaticZenRule> entry : manager.getAutomaticZenRules().entrySet()) {
            if (isOurs(entry.getValue())) return entry.getKey();
        }
        return null;
    }

    public boolean isRequested() { return ruleId() != null; }

    public boolean isActive() {
        String id = ruleId();
        if (id == null) return false;
        if (Build.VERSION.SDK_INT >= 35) {
            return manager.getAutomaticZenRuleState(id) == Condition.STATE_TRUE;
        }
        // Older Android cannot report the activation state of an individual rule.
        return manager.getAutomaticZenRule(id).isEnabled()
                && manager.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL;
    }

    public void enable() {
        if (!hasAccess()) throw new IllegalStateException("Grant Do Not Disturb access first.");
        // A fresh rule avoids inheriting a user override from a previous activation.
        disable();
        ZenPolicy.Builder policy = new ZenPolicy.Builder().disallowAllSounds()
                .allowAlarms(true).allowMedia(true).hideAllVisualEffects()
                .showInNotificationList(false).showStatusBarIcons(false).showBadges(false);
        if (Build.VERSION.SDK_INT >= 30) policy.allowConversations(ZenPolicy.CONVERSATION_SENDERS_NONE);
        ZenPolicy requested = policy.build();
        preferences.edit().putString("requested-policy", describePolicy(requested)).apply();
        AutomaticZenRule rule = new AutomaticZenRule("Quiet Shade", null,
                new ComponentName(context, MainActivity.class), conditionId, requested,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
        String id = manager.addAutomaticZenRule(rule);
        if (id == null) throw new IllegalStateException("The phone did not create the DND rule.");
        preferences.edit().putString("rule-id", id).apply();
        manager.setAutomaticZenRuleState(id, new Condition(conditionId, "Quiet Shade on", Condition.STATE_TRUE));
        captureOnSnapshot(id);
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> captureOnSnapshot(id), 1000);
    }

    public void disable() {
        if (!hasAccess()) throw new IllegalStateException("DND access is needed to remove the rule. You can also remove Quiet Shade in system DND settings.");
        String saved = preferences.getString("rule-id", null);
        for (Map.Entry<String, AutomaticZenRule> entry : manager.getAutomaticZenRules().entrySet()) {
            if ((isOurs(entry.getValue()) || entry.getKey().equals(saved)) && !manager.removeAutomaticZenRule(entry.getKey())) {
                throw new IllegalStateException("Android did not remove the rule. Open system DND settings and remove Quiet Shade.");
            }
        }
        // Direct lookup also handles firmware that omits a rule from enumeration.
        if (saved != null && manager.getAutomaticZenRule(saved) != null && !manager.removeAutomaticZenRule(saved)) {
            throw new IllegalStateException("Android did not remove Quiet Shade's saved rule.");
        }
        preferences.edit().remove("rule-id").apply();
    }

    public String diagnostics() {
        return currentDiagnostics() + "\n\nLAST ENABLE SNAPSHOT (may be older than current state):\n"
                + preferences.getString("last-on-snapshot", "No enable snapshot recorded yet.");
    }

    private void captureOnSnapshot(String id) {
        try {
            if (!hasAccess() || !id.equals(ruleId())) return;
            preferences.edit().putString("last-on-snapshot", currentDiagnostics()).apply();
        } catch (RuntimeException e) {
            preferences.edit().putString("last-on-snapshot", "Snapshot failed: " + e.getMessage()).apply();
        }
    }

    private static String describePolicy(ZenPolicy policy) {
        if (policy == null) return "null (inherits system policy)";
        return "list=" + visualState(policy.getVisualEffectNotificationList())
                + ", status=" + visualState(policy.getVisualEffectStatusBar())
                + ", badges=" + visualState(policy.getVisualEffectBadge());
    }

    private static String visualState(int state) {
        return state == ZenPolicy.STATE_DISALLOW ? "HIDE" : state == ZenPolicy.STATE_ALLOW ? "SHOW" : "UNSET";
    }

    private String currentDiagnostics() {
        String base = "Device: " + Build.MANUFACTURER + " " + Build.MODEL
                + "\nAndroid: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
                + "\nBuild: " + Build.DISPLAY + "\nQuiet Shade: 0.5"
                + "\nPackage: " + context.getPackageName()
                + "\nCaptured: " + new java.util.Date().toString() + "\nDND access: " + hasAccess();
        if (!hasAccess()) return base;
        String id = ruleId();
        NotificationManager.Policy policy = Build.VERSION.SDK_INT >= 30
                ? manager.getConsolidatedNotificationPolicy() : manager.getNotificationPolicy();
        int effects = policy.suppressedVisualEffects;
        AutomaticZenRule rule = id == null ? null : manager.getAutomaticZenRule(id);
        return base + "\nQuiet Shade rule: " + (id == null ? "absent" : "present")
                + "\nRequested visual policy: " + preferences.getString("requested-policy", "not recorded in this version")
                + "\nStored rule visual policy: " + (rule == null ? "no rule" : describePolicy(rule.getZenPolicy()))
                + "\nRule state: " + (id == null ? "off" : Build.VERSION.SDK_INT >= 35
                ? String.valueOf(manager.getAutomaticZenRuleState(id)) : "unavailable before Android 15")
                + "\nSystem DND filter: " + manager.getCurrentInterruptionFilter()
                + "\nConsolidated suppressed effects: 0x" + Integer.toHexString(effects)
                + "\nNotification list suppressed: " + ((effects & NotificationManager.Policy.SUPPRESSED_EFFECT_NOTIFICATION_LIST) != 0)
                + "\nStatus icons suppressed: " + ((effects & NotificationManager.Policy.SUPPRESSED_EFFECT_STATUS_BAR) != 0)
                + "\nThese flags report system policy, not what ColorOS actually renders.";
    }
}
