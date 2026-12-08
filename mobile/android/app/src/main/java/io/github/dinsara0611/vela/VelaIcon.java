package io.github.dinsara0611.vela;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

import java.util.Calendar;

/**
 * Vela's app icon: the sail, and in December the sail with a Santa hat. Android has no way to change an icon picture,
 * so the app has two launcher entries (LauncherDefault and LauncherXmas in the manifest) and turns on the one that
 * fits the month. It is called when you leave Vela, so the switch never closes the screen you are looking at.
 * The icon can also be chosen in Settings > Customize Vela (AppIconPlugin); that choice is kept here.
 * Some launchers remove the home-screen shortcut when the icon switches; Vela stays in the app list.
 */
final class VelaIcon {
    private VelaIcon() {}

    static boolean isDecember() {
        return Calendar.getInstance().get(Calendar.MONTH) == Calendar.DECEMBER;
    }

    /** Icons people can choose in Settings > Customize Vela ("vela" = the usual sail, with the hat in December). */
    static final String[] CHOICES = { "vela", "light", "midnight", "ocean", "sunset" };
    private static final String PREFS = "vela_icon";
    private static final String KEY = "icon";

    static String chosen(Context c) {
        String v = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "vela");
        for (String s : CHOICES) if (s.equals(v)) return v;
        return "vela";
    }

    static void choose(Context c, String icon) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, icon).apply();
    }

    private static String aliasFor(String icon) {
        if ("vela".equals(icon)) return isDecember() ? "LauncherXmas" : "LauncherDefault";
        return "Launcher" + Character.toUpperCase(icon.charAt(0)) + icon.substring(1);
    }

    static void apply(Context c) {
        try {
            PackageManager pm = c.getPackageManager();
            String want = aliasFor(chosen(c));
            String[] all = { "LauncherDefault", "LauncherXmas", "LauncherLight", "LauncherMidnight", "LauncherOcean", "LauncherSunset" };
            // Turn the wanted one on first, then the others off: there is always a way to open Vela.
            set(pm, new ComponentName(c, c.getPackageName() + "." + want), true);
            for (String a : all) if (!a.equals(want)) set(pm, new ComponentName(c, c.getPackageName() + "." + a), false);
        } catch (Exception e) {
            // Icon unchanged: nothing else depends on it.
        }
    }

    private static void set(PackageManager pm, ComponentName name, boolean on) {
        int want = on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        int now = pm.getComponentEnabledSetting(name);
        boolean isOn = now == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            || (now == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && name.getClassName().endsWith(".LauncherDefault"));
        if (isOn == on) return; // already right: no launcher refresh
        pm.setComponentEnabledSetting(name, want, PackageManager.DONT_KILL_APP);
    }
}
