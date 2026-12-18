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
 * Today's events from the calendars Android syncs on the tablet (Google, Outlook,
 * CalDAV through DAVx5…), read on the device. Boox's own Calendar is a notebook
 * whose entries stay inside it, so they can't be shown. You choose which
 * calendars appear on Home.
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

    /** One calendar on the tablet: its id, name and account. */
    static final class Book {
        long id;
        String name, account;
        int color;
    }

    static List<Book> calendars(Context c) {
        List<Book> out = new ArrayList<>();
        if (!allowed(c)) return out;
        String[] cols = {CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                CalendarContract.Calendars.ACCOUNT_NAME, CalendarContract.Calendars.CALENDAR_COLOR};
        try (Cursor cur = c.getContentResolver().query(CalendarContract.Calendars.CONTENT_URI, cols,
                CalendarContract.Calendars.VISIBLE + "=1", null, CalendarContract.Calendars.ACCOUNT_NAME + " ASC")) {
            if (cur == null) return out;
            while (cur.moveToNext()) {
                Book b = new Book();
                b.id = cur.getLong(0);
                b.name = cur.getString(1);
                b.account = cur.getString(2);
                b.color = cur.getInt(3);
                if (b.name == null || b.name.trim().isEmpty()) b.name = b.account != null ? b.account : "Calendar";
                out.add(b);
            }
        } catch (RuntimeException ignored) {}
        return out;
    }

    static java.util.Set<String> hidden(Context c) {
        return new java.util.HashSet<>(Store.prefs(c).getStringSet("calHidden", new java.util.HashSet<>()));
    }

    static boolean onHome(Context c, long id) { return !hidden(c).contains(String.valueOf(id)); }

    static void setOnHome(Context c, long id, boolean on) {
        java.util.Set<String> h = hidden(c);
        if (on) h.remove(String.valueOf(id)); else h.add(String.valueOf(id));
        Store.prefs(c).edit().putStringSet("calHidden", h).apply();
    }

    /** Leave out calendars that other people shared with you. */
    static boolean hideShared(Context c) { return Store.prefs(c).getBoolean("calHideShared", false); }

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
                CalendarContract.Instances.TITLE, CalendarContract.Instances.DISPLAY_COLOR,
                CalendarContract.Instances.CALENDAR_ID, CalendarContract.Instances.CALENDAR_ACCESS_LEVEL};
        java.util.Set<String> skip = hidden(c);
        boolean noShared = hideShared(c);
        try (Cursor cur = c.getContentResolver().query(b.build(), cols,
                CalendarContract.Instances.VISIBLE + "=1", null,
                CalendarContract.Instances.ALL_DAY + " DESC, " + CalendarContract.Instances.BEGIN + " ASC")) {
            if (cur == null) return out;
            while (cur.moveToNext()) {
                if (skip.contains(String.valueOf(cur.getLong(6)))) continue;
                // Shared with you (someone else's calendar you can only read or edit, not own).
                if (noShared && !cur.isNull(7) && cur.getInt(7) < CalendarContract.Calendars.CAL_ACCESS_OWNER) continue;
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
