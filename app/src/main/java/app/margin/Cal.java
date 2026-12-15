package app.margin;

import android.Manifest;
import android.app.Activity;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;

import java.util.ArrayList;
import java.util.List;

/**
 * Today's events from the calendars already on the tablet (Google, Exchange,
 * Boox's own…), read on the device. Optional: Margin asks only when you tap
 * "Show my calendar".
 */
final class Cal {
    private Cal() {}

    static final int REQUEST = 41;

    static final class Event {
        long id, begin, end;
        boolean allDay;
        String title;
        int color;
    }

    static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    /** Off when the user hid the section in Settings. */
    static boolean shown(Context c) { return Store.prefs(c).getBoolean("showCalendar", true); }

    static void ask(Activity a) {
        a.requestPermissions(new String[]{Manifest.permission.READ_CALENDAR}, REQUEST);
    }

    static List<Event> today(Context c) {
        List<Event> out = new ArrayList<>();
        if (!allowed(c)) return out;
        long start = Store.startOfDay(System.currentTimeMillis());
        long end = start + 86_400_000L;
        Uri.Builder b = CalendarContract.Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(b, start);
        ContentUris.appendId(b, end);
        String[] cols = {CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.TITLE, CalendarContract.Instances.DISPLAY_COLOR};
        try (Cursor cur = c.getContentResolver().query(b.build(), cols,
                CalendarContract.Instances.VISIBLE + "=1", null,
                CalendarContract.Instances.ALL_DAY + " DESC, " + CalendarContract.Instances.BEGIN + " ASC")) {
            if (cur == null) return out;
            while (cur.moveToNext()) {
                Event e = new Event();
                e.id = cur.getLong(0);
                e.begin = cur.getLong(1);
                e.end = cur.getLong(2);
                e.allDay = cur.getInt(3) == 1;
                e.title = cur.getString(4);
                e.color = cur.getInt(5);
                if (e.title == null || e.title.trim().isEmpty()) e.title = "(No title)";
                // All-day events are stored in UTC days; keep only today's.
                if (e.allDay) {
                    java.util.Calendar u = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
                    u.setTimeInMillis(e.begin);
                    java.util.Calendar l = java.util.Calendar.getInstance();
                    l.setTimeInMillis(start);
                    if (u.get(java.util.Calendar.YEAR) != l.get(java.util.Calendar.YEAR)
                            || u.get(java.util.Calendar.DAY_OF_YEAR) != l.get(java.util.Calendar.DAY_OF_YEAR)) continue;
                }
                out.add(e);
            }
        } catch (RuntimeException ignored) {
            // A calendar provider that misbehaves shouldn't take Home down.
        }
        return out;
    }

    static void open(Activity a, Event e) {
        Intent i = new Intent(Intent.ACTION_VIEW,
                ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.id));
        i.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, e.begin);
        i.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, e.end);
        try {
            a.startActivity(i);
        } catch (Exception ex) {
            Apps.openRole(a, Apps.CALENDAR);
        }
    }

    /** Opens the calendar app on today, to add an event. */
    static void add(Activity a) {
        Intent i = new Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI);
        try {
            a.startActivity(i);
        } catch (Exception ex) {
            Apps.openRole(a, Apps.CALENDAR);
        }
    }
}
