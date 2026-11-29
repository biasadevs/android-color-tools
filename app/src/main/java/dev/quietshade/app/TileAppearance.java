package dev.quietshade.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.Icon;

public final class TileAppearance {
    public static final String MOON_ICON = "moon-tile-icon";
    private TileAppearance() { }

    public static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("quiet-shade", Context.MODE_PRIVATE);
    }

    public static boolean usesMoon(Context context) {
        return preferences(context).getBoolean(MOON_ICON, false);
    }

    public static Icon icon(Context context) {
        String name = usesMoon(context) ? "ic_moon" : "ic_quiet";
        return Icon.createWithResource(context,
                context.getResources().getIdentifier(name, "drawable", context.getPackageName()));
    }
}
