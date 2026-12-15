package app.margin;

import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

/**
 * Focus sessions: a timer that narrows the launcher down to one thing. Optional
 * Do Not Disturb while it runs, and a quiet notice when it ends.
 */
final class Focus {
    private Focus() {}

    static boolean active(Context c) {
        long end = Store.prefs(c).getLong("focusEnd", 0);
        if (end == 0) return false;
        if (System.currentTimeMillis() >= end) {
            finish(c, true);
            return false;
        }
        return true;
    }

    static long remainingMs(Context c) {
        return Math.max(0, Store.prefs(c).getLong("focusEnd", 0) - System.currentTimeMillis());
    }

    static String kind(Context c) { return Store.prefs(c).getString("focusKind", "read"); }

    static String pkg(Context c) { return Store.prefs(c).getString("focusPkg", ""); }

    static String what(Context c) {
        switch (kind(c)) {
            case "read": return "Reading";
            case "write": return "Writing";
            default: {
                String p = pkg(c);
                return p.isEmpty() ? "Deep work" : Apps.label(c, p);
            }
        }
    }

    static void start(Context c, int minutes, String kind, String pkg) {
        long now = System.currentTimeMillis();
        long end = now + minutes * 60_000L;
        Store.prefs(c).edit()
                .putLong("focusStart", now)
                .putLong("focusEnd", end)
                .putInt("focusMinutes", minutes)
                .putString("focusKind", kind)
                .putString("focusPkg", pkg == null ? "" : pkg)
                .apply();
        AlarmManager am = c.getSystemService(AlarmManager.class);
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, alarm(c));
        if (Store.prefs(c).getBoolean("focusDnd", false)) setDnd(c, true);
    }

    /** Ends the session and logs the minutes actually spent. */
    static void finish(Context c, boolean completed) {
        SharedPreferences p = Store.prefs(c);
        long start = p.getLong("focusStart", 0), end = p.getLong("focusEnd", 0);
        if (end == 0) return;
        long stop = Math.min(System.currentTimeMillis(), end);
        int minutes = (int) Math.round((stop - start) / 60000.0);
        if (minutes >= 1) {
            List<JSONObject> log = Store.list(c, Store.FOCUS);
            JSONObject o = new JSONObject();
            try {
                o.put("start", start);
                o.put("minutes", minutes);
                o.put("kind", p.getString("focusKind", ""));
                o.put("what", what(c));
                o.put("completed", completed);
            } catch (JSONException ignored) {}
            log.add(o);
            while (log.size() > 1000) log.remove(0);
            Store.save(c, Store.FOCUS, log);
        }
        p.edit().remove("focusEnd").remove("focusStart").apply();
        c.getSystemService(AlarmManager.class).cancel(alarm(c));
        if (p.getBoolean("focusDnd", false)) setDnd(c, false);
    }

    private static PendingIntent alarm(Context c) {
        Intent i = new Intent(c, FocusReceiver.class);
        return PendingIntent.getBroadcast(c, 1, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static boolean dndAllowed(Context c) {
        return c.getSystemService(NotificationManager.class).isNotificationPolicyAccessGranted();
    }

    static void setDnd(Context c, boolean on) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (!nm.isNotificationPolicyAccessGranted()) return;
        try {
            nm.setInterruptionFilter(on ? NotificationManager.INTERRUPTION_FILTER_PRIORITY
                    : NotificationManager.INTERRUPTION_FILTER_ALL);
        } catch (SecurityException ignored) {}
    }

    /** {sessions today, minutes today, minutes over the last 7 days}. */
    static int[] stats(Context c) {
        long today = Store.startOfDay(System.currentTimeMillis());
        long week = today - 6 * 86_400_000L;
        int n = 0, m = 0, w = 0;
        for (JSONObject o : Store.list(c, Store.FOCUS)) {
            long s = o.optLong("start");
            if (s >= today) { n++; m += o.optInt("minutes"); }
            if (s >= week) w += o.optInt("minutes");
        }
        return new int[]{n, m, w};
    }

    /** Minutes per day for the last 7 days, oldest first. */
    static int[] week(Context c) {
        int[] d = new int[7];
        long today = Store.startOfDay(System.currentTimeMillis());
        for (JSONObject o : Store.list(c, Store.FOCUS)) {
            long s = Store.startOfDay(o.optLong("start"));
            int idx = 6 - (int) Math.round((today - s) / 86_400_000.0);
            if (idx >= 0 && idx < 7) d[idx] += o.optInt("minutes");
        }
        return d;
    }
}
