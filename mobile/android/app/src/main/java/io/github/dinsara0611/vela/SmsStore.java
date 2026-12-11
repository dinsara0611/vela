package io.github.dinsara0611.vela;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.HashSet;
import java.util.Set;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Bank SMS detections waiting for the user to add or ignore them in Vela.
 * Kept encrypted with a key in the Android Keystore, only until handled, at most 50, and deleted on Disconnect.
 */
final class SmsStore {
    private SmsStore() {}

    static final String CHANNEL = "vela-bank-review";
    static final String PREFS = "vela_sms";
    private static final String KEY = "pending_enc";
    private static final String HANDLED = "handled";
    private static final String KEY_ALIAS = "vela_bank_store";
    private static final int MAX = 50;

    static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---- settings shared by the receiver, the listener and the plugin ----
    static boolean smsOn(Context ctx) { return prefs(ctx).getBoolean("enabled", false) && !paused(ctx); }
    static boolean paused(Context ctx) { return prefs(ctx).getBoolean("paused", false); }
    /** Bank-app notification tracking: its own switch, independent of SMS tracking. */
    static boolean notifOn(Context ctx) { return prefs(ctx).getBoolean("notifEnabled", false) && !paused(ctx); }
    static final long SAME_WINDOW_MS = 15 * 60 * 1000L;

    /** "Add clear bank transactions automatically" is on in Vela. */
    static boolean autoOn(Context ctx) { return prefs(ctx).getBoolean("autoAdd", false); }

    /** Banks that have a Vela account to record into (sent by Vela; without one a detection always asks). */
    static Set<String> autoBanks(Context ctx) {
        return new HashSet<>(prefs(ctx).getStringSet("autoBanks", new HashSet<>()));
    }

    /**
     * Whether Vela will record this detection without asking: auto-add is on, the bank has an account in Vela, and it
     * is a plain payment, money in or ATM withdrawal with an amount. Card payments, reversals and anything the other
     * source already reported still go through review. Vela makes the final check when it records it.
     */
    static boolean recordsByItself(Context ctx, BankSms.Info info) {
        if (info == null || !autoOn(ctx) || !autoBanks(ctx).contains(info.bank)) return false;
        return "out".equals(info.direction) || "in".equals(info.direction) || "atm".equals(info.direction);
    }

    /**
     * After a new detection is kept: tell Vela if it's running (open or in the background, so it records it now), and
     * show Vela's own notification when Vela isn't on screen.
     */
    static void deliver(Context ctx, JSONObject item, BankSms.Info info, boolean merged) {
        // Money out of one bank and the same money into another close together: a transfer between your own
        // accounts. One "transfer" notification instead of an expense and an income.
        JSONObject partner = merged ? null : movePartner(ctx, item, info);
        if (partner != null) {
            BankSms.Info other = infoOf(partner);
            boolean out = "out".equals(info.direction);
            boolean auto = autoOn(ctx) && autoBanks(ctx).contains(info.bank) && autoBanks(ctx).contains(other.bank);
            try { item.put("auto", auto); } catch (Exception e) { /* ignore */ }
            if (auto) updateStored(ctx, item);
            if (SmsReaderPlugin.isAlive()) SmsReaderPlugin.emit(item);
            if (!SmsReaderPlugin.isForeground()) {
                NotificationManagerCompat.from(ctx).cancel(notificationId(partner.optString("id")));
                notifyMove(ctx, item, out ? info : other, out ? other : info, auto);
            }
            return;
        }
        boolean auto = recordsByItself(ctx, info) && !merged;
        try { item.put("auto", auto); } catch (Exception e) { /* ignore */ }
        if (auto) updateStored(ctx, item);
        if (SmsReaderPlugin.isAlive()) SmsReaderPlugin.emit(item);
        if (!SmsReaderPlugin.isForeground() && !merged) notify(ctx, item, info, auto);
    }

    static BankSms.Info infoOf(JSONObject o) {
        return "notification".equals(o.optString("source"))
            ? BankSms.parse(null, o.optString("body"), o.optString("bank", null))
            : BankSms.parse(o.optString("address"), o.optString("body"));
    }

    private static final java.util.regex.Pattern SHOP = java.util.regex.Pattern.compile("(?i)\\b(purchase|pos|card ending|debit card|credit card|merchant|salary|interest|refund)\\b");
    private static final java.util.regex.Pattern MOVE_WORDS = java.util.regex.Pattern.compile("(?i)\\b(transfer(red)?|ceft|slips|fund|credited|debited|deposit(ed)?|received|sent|remittance)\\b");

    /** A waiting detection from another bank going the other way, same amount and currency, within 3 hours. */
    static synchronized JSONObject movePartner(Context ctx, JSONObject item, BankSms.Info info) {
        if (info == null || !("out".equals(info.direction) || "in".equals(info.direction))) return null;
        String body = item.optString("body");
        if (SHOP.matcher(body).find() || !MOVE_WORDS.matcher(body).find()) return null;
        JSONArray list = all(ctx);
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o == null || o.optString("id").equals(item.optString("id"))) continue;
            BankSms.Info other = infoOf(o);
            if (other == null || other.bank.equals(info.bank) || other.direction.equals(info.direction)) continue;
            if (!("out".equals(other.direction) || "in".equals(other.direction))) continue;
            if (!other.currency.equals(info.currency) || Math.abs(other.value() - info.value()) >= 0.005) continue;
            if (Math.abs(o.optLong("date") - item.optLong("date")) > 3 * 3600 * 1000L) continue;
            String ob = o.optString("body");
            if (SHOP.matcher(ob).find() || !MOVE_WORDS.matcher(ob).find()) continue;
            return o;
        }
        return null;
    }

    /** "Transfer between your accounts": recorded (auto-add on) or to review. */
    static void notifyMove(Context ctx, JSONObject item, BankSms.Info out, BankSms.Info in, boolean recorded) {
        if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return;
        NotificationManager manager = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Bank transactions to review", NotificationManager.IMPORTANCE_HIGH);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
            manager.createNotificationChannel(ch);
        }
        String id = item.optString("id");
        String money = ("USD".equals(out.currency) ? "$" : "LKR".equals(out.currency) ? "Rs. " : out.currency + " ") + out.amount;
        String what = money + " moved from " + out.bank + " to " + in.bank;
        Intent open = new Intent(ctx, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        open.putExtra(recorded ? "velaRecorded" : "velaReview", id);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
        Notification hidden = new NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_vela).setColor(0xFF9B51E0)
            .setContentTitle("Vela").setContentText("Money moved between your accounts. Unlock to see it.").build();
        NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_vela)
            .setColor(0xFF9B51E0)
            .setContentTitle(recorded ? "Transfer recorded" : "Transfer between your accounts")
            .setContentText(what + (recorded ? ". Added to Vela." : ". Tap to record it."))
            .setStyle(new NotificationCompat.BigTextStyle().bigText(what + ". It isn't spending or income"
                + (recorded ? ": Vela recorded it as a transfer." : ". Tap to check and record it as a transfer.")
                + (out.bank.equals(in.bank) ? "" : " " + out.bank + "'s transfer charge is added too.")))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(hidden)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(ctx, notificationId(id) + 4, open, flags));
        try { manager.notify(notificationId(id), b.build()); } catch (SecurityException e) { /* notifications off */ }
    }

    private static synchronized void updateStored(Context ctx, JSONObject item) {
        JSONArray list = all(ctx);
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o != null && item.optString("id").equals(o.optString("id"))) {
                try { list.put(i, item); } catch (Exception e) { return; }
                save(ctx, list);
                return;
            }
        }
    }

    /** Vela couldn't record an "auto" detection after all (it needs a check): show the review notification instead. */
    static void askToReview(Context ctx, String id) {
        JSONArray list = all(ctx);
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o == null || !id.equals(o.optString("id"))) continue;
            BankSms.Info info = "notification".equals(o.optString("source"))
                ? BankSms.parse(null, o.optString("body"), o.optString("bank", null))
                : BankSms.parse(o.optString("address"), o.optString("body"));
            if (info != null) notify(ctx, o, info, false);
            return;
        }
    }

    /** The bank apps the user picked in Vela (only these are read). */
    static Set<String> bankApps(Context ctx) {
        return new HashSet<>(prefs(ctx).getStringSet("bankApps", new HashSet<>()));
    }

    /** True when the other source already reported what looks like this same transaction (so don't alert twice). */
    static synchronized boolean alreadyNotified(Context ctx, JSONObject item, BankSms.Info info) {
        JSONArray list = all(ctx);
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o == null || o.optString("id").equals(item.optString("id"))) continue;
            String src = o.optString("source", "sms");
            BankSms.Info other = "notification".equals(src)
                ? BankSms.parse(null, o.optString("body"), o.optString("bank", null))
                : BankSms.parse(o.optString("address"), o.optString("body"));
            if (BankSms.likelySame(info, item.optString("source", "sms"), item.optLong("date"), other, src, o.optLong("date"), SAME_WINDOW_MS)) return true;
        }
        // Also one that was already added or ignored a moment ago (the SMS came first and Vela recorded it at once,
        // then the bank app's notification arrived): the same money, so no second alert.
        String src = item.optString("source", "sms");
        long when = item.optLong("date");
        for (String r : prefs(ctx).getStringSet(RECENT, new HashSet<>())) {
            String[] f = r.split("\\|");
            if (f.length < 6 || src.equals(f[5])) continue;
            try {
                if (f[0].equals(info.bank) && f[1].equals(info.direction) && f[2].equals(info.currency)
                    && Math.abs(Long.parseLong(f[3]) - Math.round(info.value() * 100)) == 0
                    && Math.abs(Long.parseLong(f[4]) - when) <= SAME_WINDOW_MS) return true;
            } catch (NumberFormatException e) { /* skip */ }
        }
        return false;
    }

    private static final String RECENT = "recentDone";

    /** Remembers added/ignored detections for a short while (bank, direction, currency, cents, time, source; no text). */
    private static void rememberRecent(Context ctx, java.util.List<JSONObject> items) {
        long now = System.currentTimeMillis();
        Set<String> keep = new HashSet<>();
        for (String r : prefs(ctx).getStringSet(RECENT, new HashSet<>())) {
            String[] f = r.split("\\|");
            try { if (f.length >= 6 && now - Long.parseLong(f[4]) <= 2 * SAME_WINDOW_MS) keep.add(r); } catch (NumberFormatException e) { /* drop */ }
        }
        Set<String> fresh = new HashSet<>();
        for (JSONObject o : items) {
            BankSms.Info i = infoOf(o);
            if (i == null) continue;
            fresh.add(i.bank + "|" + i.direction + "|" + i.currency + "|" + Math.round(i.value() * 100) + "|" + o.optLong("date") + "|" + o.optString("source", "sms"));
        }
        if (fresh.isEmpty()) return;
        if (keep.size() + fresh.size() > 60) keep.clear();
        keep.addAll(fresh);
        prefs(ctx).edit().putStringSet(RECENT, keep).apply();
    }

    // ---- encrypted storage ----
    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) return ((KeyStore.SecretKeyEntry) ks.getEntry(KEY_ALIAS, null)).getSecretKey();
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build());
        return kg.generateKey();
    }

    private static String seal(String plain) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null; // no Keystore AES before Android 6
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = c.getIV();
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        }
    }

    private static String open(String sealed) {
        if (sealed == null || !sealed.contains(":")) return null;
        try {
            String[] p = sealed.split(":", 2);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(p[0], Base64.NO_WRAP)));
            return new String(c.doFinal(Base64.decode(p[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    static synchronized JSONArray all(Context ctx) {
        SharedPreferences p = prefs(ctx);
        // Vela 4.15 kept waiting messages unencrypted: move them into the encrypted store once.
        String old = p.getString("pending", null);
        if (old != null) {
            p.edit().remove("pending").apply();
            try {
                JSONArray list = new JSONArray(old);
                if (list.length() > 0 && p.getString(KEY, null) == null) save(ctx, list);
            } catch (Exception e) {
                // unreadable: drop it
            }
        }
        try {
            String stored = p.getString(KEY, null);
            String plain = stored == null ? null : stored.startsWith(PLAIN) ? stored.substring(PLAIN.length()) : open(stored);
            return new JSONArray(plain == null ? "[]" : plain);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    /** Marks the rare phone whose Keystore can't encrypt: still kept, in Vela's private app storage. */
    private static final String PLAIN = "plain:";

    private static void save(Context ctx, JSONArray list) {
        if (list.length() == 0) { prefs(ctx).edit().remove(KEY).apply(); return; }
        String sealed = seal(list.toString());
        // If this phone's Keystore fails, keep the detection rather than silently losing it (private storage only).
        prefs(ctx).edit().putString(KEY, sealed != null ? sealed : PLAIN + list.toString()).apply();
    }

    /** Added or ignored already (also from the notification), so the inbox scan doesn't offer it again. */
    static boolean isHandled(Context ctx, String id) {
        return handled(ctx).contains(id);
    }

    private static Set<String> handled(Context ctx) {
        return new HashSet<>(prefs(ctx).getStringSet(HANDLED, new HashSet<>()));
    }

    /**
     * Keeps a detection. Returns false when it's already kept or was already added/ignored (a notification update or
     * a resent SMS), so no second Vela notification is shown.
     */
    static synchronized boolean add(Context ctx, JSONObject item) {
        String id = item.optString("id");
        // The same message text from the same sender, sent or delivered again: the same transaction (one
        // notification, not two), whether the first is still waiting or was already added or ignored.
        String same = textKey(item);
        Set<String> done = handled(ctx);
        if (done.contains(id) || done.contains(same)) return false;
        JSONArray list = all(ctx);
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o != null && (id.equals(o.optString("id")) || same.equals(textKey(o)))) return false;
        }
        JSONArray out = new JSONArray();
        out.put(item);
        for (int i = 0; i < list.length() && out.length() < MAX; i++) out.put(list.opt(i));
        save(ctx, out);
        prefs(ctx).edit().putLong("lastDetected", System.currentTimeMillis()).apply();
        return true;
    }

    /** True when a message with this sender + text is already waiting (kept by the live SMS listener). */
    static synchronized boolean hasText(Context ctx, String key) {
        JSONArray list = all(ctx);
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o != null && key.equals(textKey(o))) return true;
        }
        return false;
    }

    /** A short fingerprint of sender + text (the text itself isn't kept in the handled list). */
    static String textKey(JSONObject o) {
        String text = o.optString("address", "") + "|" + o.optString("body", "").replaceAll("\s+", " ").trim();
        return "t" + Integer.toHexString(text.hashCode()) + Integer.toHexString(text.length());
    }

    /** Added or ignored in Vela: forget them, remember they're done, remove their notifications. */
    static synchronized void remove(Context ctx, Set<String> ids) { remove(ctx, ids, false); }

    /** keepNotice: recorded automatically, so Vela's "recorded" notification stays until the user swipes it away. */
    static synchronized void remove(Context ctx, Set<String> ids, boolean keepNotice) {
        JSONArray list = all(ctx);
        JSONArray out = new JSONArray();
        Set<String> doneText = new HashSet<>();
        java.util.List<JSONObject> gone = new java.util.ArrayList<>();
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o == null) continue;
            if (ids.contains(o.optString("id"))) { doneText.add(textKey(o)); gone.add(o); } else out.put(o);
        }
        save(ctx, out);
        rememberRecent(ctx, gone);
        Set<String> done = handled(ctx);
        done.addAll(ids);
        done.addAll(doneText);
        if (done.size() > 400) done.clear(); // ids carry timestamps; old ones never come back
        done.addAll(ids);
        done.addAll(doneText);
        prefs(ctx).edit().putStringSet(HANDLED, done).apply();
        if (keepNotice) return;
        NotificationManagerCompat nm = NotificationManagerCompat.from(ctx);
        for (String id : ids) nm.cancel(notificationId(id));
    }

    /** Disconnect / delete: every kept detection and its notification. */
    static synchronized void clear(Context ctx) {
        JSONArray list = all(ctx);
        NotificationManagerCompat nm = NotificationManagerCompat.from(ctx);
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o != null) nm.cancel(notificationId(o.optString("id")));
        }
        prefs(ctx).edit().remove(KEY).remove("pending").remove(HANDLED).remove(RECENT).remove("lastDetected").remove("hiddenAt").apply();
    }

    static int notificationId(String id) {
        return 700000 + Math.abs(id.hashCode() % 100000);
    }

    /**
     * "Bank transaction detected" notification. Respects the user's notification settings, shows no amounts on the
     * lock screen, opens the review screen when tapped, and can be swiped away (the detection stays in Vela).
     */
    static void notify(Context ctx, JSONObject item, BankSms.Info info) { notify(ctx, item, info, false); }

    static void notify(Context ctx, JSONObject item, BankSms.Info info, boolean recorded) {
        if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return;
        NotificationManager manager = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Bank transactions to review", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("When Vela detects a bank transaction it asks you to review it");
            ch.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
            manager.createNotificationChannel(ch);
        }
        String id = item.optString("id");
        Intent open = new Intent(ctx, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        open.putExtra("velaReview", id);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent tap = PendingIntent.getActivity(ctx, notificationId(id), open, flags);
        String money = ("USD".equals(info.currency) ? "$" : "LKR".equals(info.currency) ? "Rs. " : info.currency + " ") + info.amount;
        String text = "out".equals(info.direction) ? money + " spent from " + info.bank + "."
            : "in".equals(info.direction) ? money + " received in " + info.bank + "."
            : "atm".equals(info.direction) ? money + " ATM withdrawal from " + info.bank + "."
            : "cardpay".equals(info.direction) ? money + " paid to your " + info.bank + " card."
            : money + " reversal at " + info.bank + ".";
        if (recorded) {
            // Recorded without asking: say so, with the amount and bank; tapping opens Vela. No amounts on the lock screen.
            String kind = "out".equals(info.direction) ? "Expense recorded" : "in".equals(info.direction) ? "Income recorded" : "Cash withdrawal recorded";
            String what = "out".equals(info.direction) ? money + " spent from " + info.bank
                : "in".equals(info.direction) ? money + " received in " + info.bank
                : money + " taken out at an ATM from " + info.bank;
            Notification hidden = new NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_vela).setColor(0xFF9B51E0)
                .setContentTitle("Vela").setContentText("A bank transaction was recorded. Unlock to see it.").build();
            Intent see = new Intent(ctx, MainActivity.class);
            see.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            see.putExtra("velaRecorded", id);
            NotificationCompat.Builder r = new NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_vela)
                .setColor(0xFF9B51E0)
                .setContentTitle(kind)
                .setContentText(what + ". Added to Vela.")
                .setStyle(new NotificationCompat.BigTextStyle().bigText(what + ". Vela added it to your " + info.bank + " account. Tap to see it, or to change or delete it."))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(hidden)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(ctx, notificationId(id) + 3, see, flags));
            try { manager.notify(notificationId(id), r.build()); } catch (SecurityException e) { /* notifications off */ }
            return;
        }
        Notification publicVersion = new NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_vela)
            .setColor(0xFF9B51E0)
            .setContentTitle("Vela")
            .setContentText("Bank transaction detected. Unlock to review.")
            .build();
        NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_vela)
            .setColor(0xFF9B51E0)
            .setContentTitle("Bank transaction detected")
            .setContentText(text + " Add it, ignore it, or tap to review.")
            .setStyle(new NotificationCompat.BigTextStyle().bigText(text + " Tap Add to add it to Vela, Ignore to skip it, or tap here to check the details first."))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(tap);
        // Buttons: "Add" opens Vela and adds it (a clear payment, money in or an ATM withdrawal); "Ignore" forgets it
        // without opening Vela. Payments to your own card and reversals need the review screen, so they get Ignore only.
        // On Android 12+ both need the phone unlocked first.
        boolean addable = "out".equals(info.direction) || "in".equals(info.direction) || "atm".equals(info.direction);
        if (addable) {
            Intent add = new Intent(ctx, MainActivity.class);
            add.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            add.putExtra("velaReview", id);
            add.putExtra("velaAdd", true);
            PendingIntent addTap = PendingIntent.getActivity(ctx, notificationId(id) + 1, add, flags);
            b.addAction(new NotificationCompat.Action.Builder(0, "Add", addTap).setAuthenticationRequired(true).build());
        }
        Intent ignore = new Intent(ctx, NotificationActionReceiver.class);
        ignore.setAction(NotificationActionReceiver.IGNORE);
        ignore.putExtra("id", id);
        PendingIntent ignoreTap = PendingIntent.getBroadcast(ctx, notificationId(id) + 2, ignore, flags);
        b.addAction(new NotificationCompat.Action.Builder(0, "Ignore", ignoreTap).setAuthenticationRequired(true).build());
        try {
            manager.notify(notificationId(id), b.build());
        } catch (SecurityException e) {
            // Notifications not allowed: the detection still waits in Vela.
        }
    }
}
