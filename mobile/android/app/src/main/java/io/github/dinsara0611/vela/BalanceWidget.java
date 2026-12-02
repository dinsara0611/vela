package io.github.dinsara0611.vela;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.view.View;
import android.widget.RemoteViews;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Home-screen widgets, each with its own look (a bank card, a budget ring, a bills calendar, goal rings, a 7-day
 * chart) and several sizes, with an eye button that hides the amounts. Amounts are hidden by default (anyone can see a home screen)
 * and show only after the fingerprint or the phone's PIN (WidgetUnlockActivity). The app sends the figures, already
 * formatted, whenever they change (see BalanceWidgetPlugin); the widget itself never reads Vela's data.
 * This class is the balances widget; BudgetWidget, BillsWidget, GoalsWidget and RecentWidget show other parts.
 */
public class BalanceWidget extends AppWidgetProvider {
    static final String PREFS = "vela_widget";
    static final String KEY_DATA = "data";
    static final String KEY_HIDDEN = "hidden";
    static final String ACTION_TOGGLE = "io.github.dinsara0611.vela.WIDGET_TOGGLE";
    static final String OPEN_URL = "io.github.dinsara0611.vela://widget/";
    /** One tap on a widget: show its amounts and get ready to open. A second tap soon after opens Vela. */
    static final String ACTION_TAP = "io.github.dinsara0611.vela.WIDGET_TAP";
    static final long DOUBLE_TAP_MS = 1500;
    private static final String KEY_ARMED = "armed_until_";

    /** True for a short time after the first tap: the widget then opens Vela on the next tap. */
    static boolean armed(Context c, String kind) {
        return System.currentTimeMillis() < c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_ARMED + kind, 0);
    }

    /** Arms the widget for a second tap, then (after the time is up) draws it back to "one tap shows". */
    static void arm(Context c, String kind, String hint, Runnable redraw, android.content.BroadcastReceiver.PendingResult wait) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_ARMED + kind, System.currentTimeMillis() + DOUBLE_TAP_MS).apply();
        redraw.run();
        try { android.widget.Toast.makeText(c, hint, android.widget.Toast.LENGTH_SHORT).show(); } catch (Exception e) { /* no message: still works */ }
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            try { redraw.run(); } finally { if (wait != null) wait.finish(); }
        }, DOUBLE_TAP_MS + 100);
    }
    static final String MASK = "Rs. ••••";


    /** Which part of the figures this widget shows (a key in the data the app sends). */
    protected String kind() { return "balances"; }
    /** Where a tap on the widget opens Vela. */
    protected String opens() { return "home"; }
    protected String emptyTitle() { return "All accounts"; }

    static String hiddenKey(String kind) { return "balances".equals(kind) ? KEY_HIDDEN : KEY_HIDDEN + "_" + kind; }

    static boolean isHidden(Context c) { return isHidden(c, "balances"); }

    static boolean isHidden(Context c, String kind) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(hiddenKey(kind), true);
    }

    /**
     * December snow: flakes fall slowly behind the widget's figures. Only in December, only while the app's
     * "Snow in December" switch is on, and never when the phone's animations are turned off.
     */
    static boolean snowWanted(Context c) {
        if (java.util.Calendar.getInstance().get(java.util.Calendar.MONTH) != java.util.Calendar.DECEMBER) return false;
        try {
            if (android.provider.Settings.Global.getFloat(c.getContentResolver(), android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) return false;
        } catch (Exception e) { /* setting missing: keep the snow */ }
        try {
            String raw = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_DATA, null);
            return raw == null || new JSONObject(raw).optBoolean("snow", true);
        } catch (Exception e) {
            return true;
        }
    }

    /** Puts the falling snow into a widget (or takes it out after December). */
    static void addSnow(Context c, RemoteViews v, int seed) {
        v.removeAllViews(R.id.w_snow);
        if (!snowWanted(c)) return;
        RemoteViews s = new RemoteViews(c.getPackageName(), R.layout.widget_snow);
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            // Each widget gets its own flakes (the same pattern, shifted), so two widgets side by side never match.
            int k = seed & 0x7FFFFFFF;
            s.setViewLayoutMargin(R.id.w_snow_far, RemoteViews.MARGIN_TOP, -(k % 70), android.util.TypedValue.COMPLEX_UNIT_DIP);
            s.setViewLayoutMargin(R.id.w_snow_near, RemoteViews.MARGIN_TOP, -((k / 70) % 100), android.util.TypedValue.COMPLEX_UNIT_DIP);
            s.setViewLayoutMargin(R.id.w_snow_near, RemoteViews.MARGIN_START, -(20 + (k / 7000) % 60), android.util.TypedValue.COMPLEX_UNIT_DIP);
        }
        // Start both layers moving at once, so the whole widget has snow from the first moment.
        s.showNext(R.id.w_snow_far);
        s.showNext(R.id.w_snow_near);
        v.addView(R.id.w_snow, s);
    }

    /** Redraws every Vela widget on the home screen. */
    static void refreshAll(Context c) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(c);
        BalanceWidget[] all = { new BalanceWidget(), new BudgetWidget(), new BillsWidget(), new GoalsWidget(), new RecentWidget() };
        for (BalanceWidget w : all) {
            int[] ids = mgr.getAppWidgetIds(new ComponentName(c, w.getClass()));
            for (int id : ids) w.draw(c, mgr, id);
        }
        QuickAddWidget.refresh(c);
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager mgr, int[] ids) {
        for (int id : ids) draw(c, mgr, id);
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        super.onReceive(c, intent);
        if (ACTION_TOGGLE.equals(intent.getAction())) {
            // The eye on a shown widget hides it again (showing goes through the fingerprint check).
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(hiddenKey(kind()), true).apply();
            AppWidgetManager mgr = AppWidgetManager.getInstance(c);
            for (int id : mgr.getAppWidgetIds(new ComponentName(c, getClass()))) draw(c, mgr, id);
        } else if (ACTION_TAP.equals(intent.getAction())) {
            // A tap on a shown widget: get ready; a second tap soon after opens Vela.
            AppWidgetManager mgr = AppWidgetManager.getInstance(c);
            int[] ids = mgr.getAppWidgetIds(new ComponentName(c, getClass()));
            arm(c, kind(), "Tap again to open Vela", () -> { for (int id : ids) draw(c, mgr, id); }, goAsync());
        }
    }

    static PendingIntent openApp(Context c, String what, int code) {
        Intent open = new Intent(Intent.ACTION_VIEW, Uri.parse(OPEN_URL + what), c, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(c, code, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager mgr, int id, android.os.Bundle options) {
        draw(c, mgr, id); // resized: the small or the big layout
    }

    /** Each widget has its own look: a small layout (2 x 2 and smaller) and a big one (wider and taller). */
    protected int smallLayout() { return R.layout.widget_balances_small; }
    protected int bigLayout() { return R.layout.widget_balances_big; }
    /** One row tall (or any very short size): icon or ring, the main figure and one line. */
    protected int shortLayout() { return R.layout.widget_balances_short; }
    /** A tall (square) layout, or 0 when the widget has none. Balances: the same card with room for four accounts. */
    protected int tallLayout() { return getClass() == BalanceWidget.class ? R.layout.widget_balances_big : 0; }
    /** The size being drawn (0 short, 1 small, 2 big, 3 tall) and when Vela last sent figures. */
    protected int size;
    protected String updated = "";

    /** The short layout's figures: the title, the amount and one line. Widgets with a ring or a date add those. */
    protected void fillShort(Context c, RemoteViews v, JSONObject d, boolean hidden, boolean none) throws Exception {
        v.setTextViewText(R.id.w_title, d.optString("title", emptyTitle()));
        v.setTextViewText(R.id.w_total, hidden || none ? MASK : d.optString("big", MASK));
        v.setTextColor(R.id.w_total, !hidden && d.optBoolean("minus", false) ? 0xFFFFB3BD : WHITE);
        v.setTextViewText(R.id.w_sub, none ? "Open Vela to load" : d.optString("count", ""));
    }

    static final int WHITE = 0xFFFFFFFF, SOFT = 0xFFEDEDEE, RED = 0xFFFF5C6C, GREEN = 0xFF1EE88A;
    static final int[] ROWS = { R.id.w_row1, R.id.w_row2, R.id.w_row3, R.id.w_row4 };
    static final int[] NAMES = { R.id.w_name1, R.id.w_name2, R.id.w_name3, R.id.w_name4 };
    static final int[] AMOUNTS = { R.id.w_amt1, R.id.w_amt2, R.id.w_amt3, R.id.w_amt4 };

    static String mask(boolean hidden, String s) { return hidden ? "••••" : s; }

    /** Fills the layout with this widget's figures. d is empty when Vela has not sent any yet. */
    protected void fill(Context c, RemoteViews v, JSONObject d, boolean hidden, boolean small, boolean none) throws Exception {
        // Balances: the total and, when there is room, each account and when the figures were updated.
        v.setTextViewText(R.id.w_title, d.optString("title", "All accounts"));
        String big = hidden || none ? MASK : d.optString("big", MASK);
        v.setTextViewText(R.id.w_total, big);
        v.setTextColor(R.id.w_total, !hidden && d.optBoolean("minus", false) ? 0xFFFFB3BD : WHITE);
        if (small) {
            fit(v, R.id.w_total, big, 20f);
            v.setTextViewText(R.id.w_sub, none ? "Open Vela to load" : d.optString("count", ""));
            return;
        }
        JSONArray rows = d.optJSONArray("rows");
        int room = size == 3 ? 4 : 3; // a tall widget has room for four accounts, a wide one for three
        for (int i = 0; i < ROWS.length; i++) {
            JSONObject a = i < room && rows != null && i < rows.length() ? rows.getJSONObject(i) : null;
            v.setViewVisibility(ROWS[i], a == null ? View.GONE : View.VISIBLE);
            if (a == null) continue;
            v.setTextViewText(NAMES[i], a.optString("name", ""));
            v.setTextViewText(AMOUNTS[i], mask(hidden, a.optString("amount", "")));
            v.setTextColor(AMOUNTS[i], !hidden && a.optBoolean("minus", false) ? 0xFFFFB3BD : SOFT);
        }
        int more = rows == null ? 0 : rows.length() - room;
        v.setTextViewText(R.id.w_updated, none ? "Open Vela to load your figures" : (more > 0 ? "+" + more + " more · " : "") + updated);
    }

    /** Long amounts step down so they fit a small widget. */
    static void fit(RemoteViews v, int id, String text, float base) {
        v.setTextViewTextSize(id, android.util.TypedValue.COMPLEX_UNIT_SP, text.length() > 14 ? base - 5 : text.length() > 11 ? base - 3 : base);
    }

    /** A progress ring: a faint full circle and the done part in the colour (red and full when over 100%). */
    static Bitmap ring(int pct, int color) {
        int size = 240;
        float stroke = 24f;
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        RectF r = new RectF(stroke / 2 + 2, stroke / 2 + 2, size - stroke / 2 - 2, size - stroke / 2 - 2);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(stroke);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor((color & 0x00FFFFFF) | 0x33000000);
        cv.drawArc(r, 0, 360, false, p);
        boolean over = pct > 100;
        p.setColor(over ? RED : color);
        float sweep = over ? 360f : Math.max(0, pct) * 3.6f;
        if (sweep > 0) cv.drawArc(r, -90, Math.max(sweep, 2f), false, p);
        return b;
    }

    /** Seven bars, one per day (today last and brightest), with the day letters under them when there is room. */
    static Bitmap bars(JSONArray week, int color, boolean labels) {
        int w = 420, h = labels ? 150 : 130;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setColor(0xBFFFFFFF);
        t.setTextSize(24f);
        t.setTextAlign(Paint.Align.CENTER);
        int n = week == null ? 0 : Math.min(7, week.length());
        float slot = w / 7f, bw = slot * 0.5f, base = labels ? h - 32 : h - 2, top = 4;
        for (int i = 0; i < 7; i++) {
            JSONObject day = n == 7 ? week.optJSONObject(i) : null;
            int pct = day == null ? 0 : Math.max(0, Math.min(100, day.optInt("h", 0)));
            float bh = Math.max(bw * 0.6f, (base - top) * pct / 100f);
            float x = slot * i + (slot - bw) / 2;
            p.setColor(i == 6 ? color : (color & 0x00FFFFFF) | (pct > 0 ? 0x73000000 : 0x2E000000));
            cv.drawRoundRect(new RectF(x, base - bh, x + bw, base), bw / 2, bw / 2, p);
            if (labels && day != null) cv.drawText(day.optString("d", ""), x + bw / 2, h - 6, t);
        }
        return b;
    }

    void draw(Context c, AppWidgetManager mgr, int id) {
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            // The launcher picks the biggest layout that fits as the widget is resized: never squeezed.
            java.util.Map<android.util.SizeF, RemoteViews> bySize = new java.util.HashMap<>();
            bySize.put(new android.util.SizeF(40f, 30f), build(c, 0));
            bySize.put(new android.util.SizeF(100f, 105f), build(c, 1));
            bySize.put(new android.util.SizeF(230f, 110f), build(c, 2));
            if (tallLayout() != 0) bySize.put(new android.util.SizeF(150f, 190f), build(c, 3));
            mgr.updateAppWidget(id, new RemoteViews(bySize));
        } else {
            android.os.Bundle o = mgr.getAppWidgetOptions(id);
            int w = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0);
            int h = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0);
            mgr.updateAppWidget(id, build(c, tallLayout() != 0 && w >= 150 && h >= 190 ? 3 : w >= 230 && h >= 110 ? 2 : h >= 105 ? 1 : 0));
        }
    }

    /** size: 0 short, 1 small, 2 big, 3 tall (same figures as big). */
    private RemoteViews build(Context c, int size) {
        boolean small = size == 1;
        RemoteViews v = new RemoteViews(c.getPackageName(), size == 0 ? shortLayout() : small ? smallLayout() : size == 3 ? tallLayout() : bigLayout());
        addSnow(c, v, kind().hashCode() * 31 + size);
        String kind = kind();
        boolean hidden = isHidden(c, kind);
        JSONObject d = null;
        try {
            String raw = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_DATA, null);
            JSONObject all = raw == null ? null : new JSONObject(raw);
            d = all == null ? null : all.optJSONObject(kind);
            updated = all == null ? "" : all.optString("updated", "");
        } catch (Exception e) {
            d = null;
        }
        this.size = size;
        try {
            if (size == 0) fillShort(c, v, d == null ? new JSONObject() : d, hidden, d == null);
            else fill(c, v, d == null ? new JSONObject() : d, hidden, small, d == null);
        } catch (Exception e) {
            // Unreadable figures: keep the layout's own text, never crash the home screen.
        }
        v.setImageViewResource(R.id.w_eye, hidden ? R.drawable.ic_widget_eye_off : R.drawable.ic_widget_eye);
        v.setContentDescription(R.id.w_eye, hidden ? "Show amounts" : "Hide amounts");
        int code = kind.hashCode() & 0xFFFF;
        if (hidden) {
            // Hidden: a tap (on the eye or anywhere) asks for the fingerprint first, then shows the amounts.
            PendingIntent unlock = WidgetUnlockActivity.intent(c, kind, code + 3);
            v.setOnClickPendingIntent(R.id.w_eye, unlock);
            v.setOnClickPendingIntent(R.id.w_body, unlock);
            return v;
        }
        Intent toggle = new Intent(c, getClass()).setAction(ACTION_TOGGLE);
        v.setOnClickPendingIntent(R.id.w_eye, PendingIntent.getBroadcast(c, code, toggle, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        if (armed(c, kind)) {
            v.setOnClickPendingIntent(R.id.w_body, openApp(c, opens(), code + 1));
        } else {
            Intent tap = new Intent(c, getClass()).setAction(ACTION_TAP);
            v.setOnClickPendingIntent(R.id.w_body, PendingIntent.getBroadcast(c, code + 2, tap, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }
        return v;
    }
}
