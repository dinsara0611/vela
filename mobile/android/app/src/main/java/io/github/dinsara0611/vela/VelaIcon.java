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
    /** "My color": the icon in Vela's color, "c_" + one of these (the app picks the closest for a color of your own). */
    static final String[] COLORS = { "violet", "indigo", "blue", "cyan", "teal", "green", "gold", "orange", "red", "pink", "aurora", "ocean", "sunset", "forest", "flame", "galaxy", "candy", "lagoon", "royal", "lime" };

    static boolean known(String icon) {
        if (icon == null) return false;
        for (String s : CHOICES) if (s.equals(icon)) return true;
        if (icon.startsWith("c_")) for (String s : COLORS) if (s.equals(icon.substring(2))) return true;
        return false;
    }
    private static final String PREFS = "vela_icon";
    private static final String KEY = "icon";

    static String chosen(Context c) {
        String v = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "vela");
        return known(v) ? v : "vela";
    }

    static void choose(Context c, String icon) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, icon).apply();
    }

    private static String aliasFor(String icon) {
        if ("vela".equals(icon)) return isDecember() ? "LauncherXmas" : "LauncherDefault";
        if (icon.startsWith("c_")) return "LauncherC" + Character.toUpperCase(icon.charAt(2)) + icon.substring(3);
        return "Launcher" + Character.toUpperCase(icon.charAt(0)) + icon.substring(1);
    }

    static void apply(Context c) {
        try {
            PackageManager pm = c.getPackageManager();
            String want = aliasFor(chosen(c));
            java.util.List<String> all = new java.util.ArrayList<>(java.util.Arrays.asList("LauncherDefault", "LauncherXmas", "LauncherLight", "LauncherMidnight", "LauncherOcean", "LauncherSunset"));
            for (String k : COLORS) all.add("LauncherC" + Character.toUpperCase(k.charAt(0)) + k.substring(1));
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
