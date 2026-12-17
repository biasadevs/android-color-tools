package dev.local.densitytile;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Point;
import android.os.Process;
import android.util.Log;
import org.lsposed.hiddenapibypass.HiddenApiBypass;

final class Density {
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("widths", Context.MODE_PRIVATE); }
    static boolean granted(Context c) { return c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED; }
    private static Object wm;
    private static synchronized Object call(String name, Class<?>[] types, Object... args) throws Exception {
        if (wm == null) {
            HiddenApiBypass.addHiddenApiExemptions("Landroid/view/WindowManagerGlobal;", "Landroid/view/IWindowManager;");
            wm = Class.forName("android.view.WindowManagerGlobal").getDeclaredMethod("getWindowManagerService").invoke(null);
        }
        try { return Class.forName("android.view.IWindowManager").getMethod(name, types).invoke(wm, args); }
        catch (java.lang.reflect.InvocationTargetException e) { throw new Exception(e.getCause()); }
    }
    static Point size() throws Exception {
        Point p = new Point();
        call("getInitialDisplaySize", new Class<?>[]{int.class, Point.class}, 0, p);
        if (p.x <= 0 || p.y <= 0) throw new Exception("Active panel is not ready");
        return p;
    }
    static boolean inner() throws Exception { Point p = size(); return Math.min(p.x,p.y) > 1600; }
    static int current() throws Exception { return (Integer)call("getBaseDisplayDensity",new Class<?>[]{int.class},0); }
    static int toDpi(int pixels, int dp) {
        // Developer Options displays integer dp truncated from the density ratio.
        int dpi = (int)Math.floor(pixels * 160.0 / dp);
        if (dpi < 200 || dpi > 800) throw new IllegalArgumentException("Resulting density must be between 200 and 800 DPI");
        return dpi;
    }
    static int target(Context c) throws Exception {
        Point p = size(); boolean inside = Math.min(p.x,p.y) > 1600;
        return toDpi(Math.min(p.x,p.y),prefs(c).getInt(inside ? "inner" : "cover",inside ? 732 : 371));
    }
    static void set(int dpi) throws Exception {
        if (dpi < 200 || dpi > 800) throw new IllegalArgumentException("Density out of range");
        call("setForcedDisplayDensityForUser",new Class<?>[]{int.class,int.class,int.class},0,dpi,Process.myUid()/100000);
    }
    static String apply(Context c, String source) throws Exception {
        if (!granted(c)) throw new Exception("Grant WRITE_SECURE_SETTINGS with ADB first");
        int dpi=target(c);
        if (current()!=dpi) set(dpi);
        String result = (inner()?"Inner":"Cover")+" preset applied · "+dpi+" DPI";
        prefs(c).edit().putString("last",result+"\n"+source+" · "+java.text.DateFormat.getDateTimeInstance().format(new java.util.Date())).apply();
        Log.i("WidthKeeper",result+" ("+source+")");
        return result;
    }
    static void reset(Context c) throws Exception {
        call("clearForcedDisplayDensityForUser",new Class<?>[]{int.class,int.class},0,Process.myUid()/100000);
        prefs(c).edit().putString("last","System density restored").apply();
    }
    static void error(Context c, Exception e) {
        prefs(c).edit().putString("last","Could not apply: "+e.getMessage()).apply(); Log.e("WidthKeeper","Apply failed",e);
    }
}
