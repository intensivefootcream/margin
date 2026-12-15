package app.margin;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Process;
import android.provider.Settings;

import java.util.HashMap;
import java.util.Map;

/**
 * Optional: minutes spent in reading and writing apps today, from Android's own
 * usage history. Needs "Usage access", which you switch on yourself. The data
 * never leaves the device.
 */
final class Usage {
    private Usage() {}

    static boolean allowed(Context c) {
        AppOpsManager ops = c.getSystemService(AppOpsManager.class);
        int mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(), c.getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    static Intent settingsIntent(Context c) {
        Intent i = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
        i.setData(Uri.parse("package:" + c.getPackageName()));
        return i;
    }

    /** {readMinutes, writeMinutes} for today. */
    static int[] today(Context c) {
        int[] out = {0, 0};
        if (!allowed(c)) return out;
        UsageStatsManager um = c.getSystemService(UsageStatsManager.class);
        long now = System.currentTimeMillis();
        long start = Store.startOfDay(now);
        Map<String, Long> fg = new HashMap<>();
        Map<String, Long> resumedAt = new HashMap<>();
        UsageEvents ev = um.queryEvents(start, now);
        UsageEvents.Event e = new UsageEvents.Event();
        while (ev != null && ev.hasNextEvent()) {
            ev.getNextEvent(e);
            String pkg = e.getPackageName();
            int type = e.getEventType();
            if (type == UsageEvents.Event.ACTIVITY_RESUMED) {
                resumedAt.put(pkg, e.getTimeStamp());
            } else if (type == UsageEvents.Event.ACTIVITY_PAUSED || type == UsageEvents.Event.ACTIVITY_STOPPED) {
                Long r = resumedAt.remove(pkg);
                if (r != null) fg.put(pkg, fg.getOrDefault(pkg, 0L) + (e.getTimeStamp() - r));
            } else if (type == UsageEvents.Event.SCREEN_NON_INTERACTIVE) {
                for (Map.Entry<String, Long> r : resumedAt.entrySet()) {
                    fg.put(r.getKey(), fg.getOrDefault(r.getKey(), 0L) + (e.getTimeStamp() - r.getValue()));
                }
                resumedAt.clear();
            }
        }
        for (Map.Entry<String, Long> r : resumedAt.entrySet()) {
            fg.put(r.getKey(), fg.getOrDefault(r.getKey(), 0L) + (now - r.getValue()));
        }
        long read = 0, write = 0;
        for (Map.Entry<String, Long> m : fg.entrySet()) {
            String k = Apps.kind(c, m.getKey());
            if ("read".equals(k)) read += m.getValue();
            else if ("write".equals(k)) write += m.getValue();
        }
        // Typed notes and the journal inside Margin count as writing.
        write += Store.prefs(c).getLong("writeMs_" + Store.dayKey(now), 0);
        out[0] = (int) (read / 60000);
        out[1] = (int) (write / 60000);
        return out;
    }

    /** Margin's own note editor reports its writing time here. */
    static void addWriting(Context c, long ms) {
        if (ms <= 0 || ms > 6 * 3600_000L) return;
        String k = "writeMs_" + Store.dayKey(System.currentTimeMillis());
        Store.prefs(c).edit().putLong(k, Store.prefs(c).getLong(k, 0) + ms).apply();
    }
}
