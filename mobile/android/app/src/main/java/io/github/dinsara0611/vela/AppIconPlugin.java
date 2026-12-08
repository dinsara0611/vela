package io.github.dinsara0611.vela;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Settings > Customize Vela: which app icon to use. Only the choice is saved here; VelaIcon switches the launcher
 * entry when you leave Vela, so the screen you are on is never closed by the switch.
 */
@CapacitorPlugin(name = "AppIcon")
public class AppIconPlugin extends Plugin {
    @PluginMethod
    public void get(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("icon", VelaIcon.chosen(getContext()));
        call.resolve(ret);
    }

    @PluginMethod
    public void set(PluginCall call) {
        String icon = call.getString("icon", "vela");
        boolean known = false;
        for (String s : VelaIcon.CHOICES) if (s.equals(icon)) known = true;
        if (!known) { call.reject("Unknown icon"); return; }
        VelaIcon.choose(getContext(), icon);
        JSObject ret = new JSObject();
        ret.put("icon", icon);
        call.resolve(ret);
    }
}
