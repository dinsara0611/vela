package io.github.dinsara0611.vela;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

import java.util.Calendar;

/**
 * Vela's app icon: the sail, and in December the sail with a Santa hat. Android has no way to change an icon picture,
 * so the app has two launcher entries (LauncherDefault and LauncherXmas in the manifest) and turns on the one that
 * fits the month. It is called when you leave Vela, so the switch never closes the screen you are looking at.
 * Some launchers remove the home-screen shortcut when the icon switches; Vela stays in the app list.
 */
final class VelaIcon {
    private VelaIcon() {}

    static boolean isDecember() {
        return Calendar.getInstance().get(Calendar.MONTH) == Calendar.DECEMBER;
    }

    static void apply(Context c) {
        try {
            PackageManager pm = c.getPackageManager();
            ComponentName normal = new ComponentName(c, c.getPackageName() + ".LauncherDefault");
            ComponentName xmas = new ComponentName(c, c.getPackageName() + ".LauncherXmas");
            boolean wantXmas = isDecember();
            // Turn the wanted one on first, then the other off: there is always a way to open Vela.
            set(pm, wantXmas ? xmas : normal, true);
            set(pm, wantXmas ? normal : xmas, false);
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
