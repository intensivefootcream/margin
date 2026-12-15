package app.margin;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Everything Margin keeps lives in the app's private storage on this device:
 * small JSON files for notes, tasks, recent books and focus sessions, plus
 * settings. Nothing is synced anywhere.
 */
final class Store {
    static final String NOTES = "notes.json";
    static final String TASKS = "tasks.json";
    static final String RECENT = "recent.json";
    static final String FOCUS = "focus.json";
    static final String LIBRARY = "library.json";

    private Store() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("margin", Context.MODE_PRIVATE);
    }

    static synchronized JSONArray read(Context c, String name) {
        File f = new File(c.getFilesDir(), name);
        if (!f.exists()) return new JSONArray();
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int off = 0;
            while (off < b.length) {
                int n = in.read(b, off, b.length - off);
                if (n < 0) break;
                off += n;
            }
            return new JSONArray(new String(b, 0, off, StandardCharsets.UTF_8));
        } catch (IOException | JSONException e) {
            return new JSONArray();
        }
    }

    /** Writes via a temporary file, so a crash never leaves half a file. */
    static synchronized void write(Context c, String name, JSONArray a) {
        File dir = c.getFilesDir();
        File tmp = new File(dir, name + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(a.toString().getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (IOException e) {
            return;
        }
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(new File(dir, name));
    }

    static List<JSONObject> list(Context c, String name) {
        JSONArray a = read(c, name);
        List<JSONObject> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null) out.add(o);
        }
        return out;
    }

    static void save(Context c, String name, List<JSONObject> items) {
        JSONArray a = new JSONArray();
        for (JSONObject o : items) a.put(o);
        write(c, name, a);
    }

    static long newId() { return System.currentTimeMillis() * 1000 + (long) (Math.random() * 1000); }

    // ---- notes --------------------------------------------------------------

    /** Notes, newest edit first, pinned ones on top. */
    static List<JSONObject> notes(Context c) {
        List<JSONObject> n = list(c, NOTES);
        Collections.sort(n, (a, b) -> {
            int p = Boolean.compare(b.optBoolean("pinned"), a.optBoolean("pinned"));
            if (p != 0) return p;
            return Long.compare(b.optLong("updated"), a.optLong("updated"));
        });
        return n;
    }

    static JSONObject note(Context c, long id) {
        for (JSONObject o : list(c, NOTES)) if (o.optLong("id") == id) return o;
        return null;
    }

    private static final String[] SYNC_KEYS = {"syncFile", "notionId"};

    static void putNote(Context c, JSONObject note) {
        synchronized (Store.class) {
            List<JSONObject> all = list(c, NOTES);
            boolean found = false;
            for (int i = 0; i < all.size(); i++) {
                JSONObject old = all.get(i);
                if (old.optLong("id") == note.optLong("id")) {
                    // Keep where the note was copied to, even if the caller's copy is older.
                    for (String k : SYNC_KEYS) {
                        if (!note.has(k) && old.has(k)) {
                            try { note.put(k, old.opt(k)); } catch (JSONException ignored) {}
                        }
                    }
                    all.set(i, note);
                    found = true;
                }
            }
            if (!found) all.add(note);
            save(c, NOTES, all);
        }
        Sync.note(c, note);
    }

    /** Sets one field of a stored note without syncing it again. */
    static void setNoteField(Context c, long id, String key, String value) {
        synchronized (Store.class) {
            List<JSONObject> all = list(c, NOTES);
            for (JSONObject o : all) {
                if (o.optLong("id") == id) {
                    try { o.put(key, value); } catch (JSONException ignored) {}
                }
            }
            save(c, NOTES, all);
        }
    }

    static void deleteNote(Context c, long id) {
        List<JSONObject> all = list(c, NOTES);
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).optLong("id") == id) all.remove(i);
        save(c, NOTES, all);
    }

    static JSONObject newNote(String kind, String title, String body) {
        JSONObject o = new JSONObject();
        long now = System.currentTimeMillis();
        try {
            o.put("id", newId());
            o.put("kind", kind);
            o.put("title", title);
            o.put("body", body);
            o.put("created", now);
            o.put("updated", now);
        } catch (JSONException ignored) {}
        return o;
    }

    /** Today's journal page, created on first use. */
    static JSONObject journalToday(Context c) {
        String day = dayKey(System.currentTimeMillis());
        for (JSONObject o : list(c, NOTES)) {
            if ("journal".equals(o.optString("kind")) && day.equals(o.optString("day"))) return o;
        }
        JSONObject o = newNote("journal", longDate(System.currentTimeMillis()), "");
        try { o.put("day", day); } catch (JSONException ignored) {}
        putNote(c, o);
        return o;
    }

    /** Appends a saved quote or AI answer to one running "Highlights" note. */
    static JSONObject appendToHighlights(Context c, String text) {
        JSONObject h = null;
        for (JSONObject o : list(c, NOTES)) if ("highlights".equals(o.optString("kind"))) h = o;
        if (h == null) h = newNote("highlights", "Highlights", "");
        String body = h.optString("body");
        String entry = "— " + shortDate(System.currentTimeMillis()) + "\n" + text.trim() + "\n";
        try {
            h.put("body", body.isEmpty() ? entry : body + "\n" + entry);
            h.put("updated", System.currentTimeMillis());
        } catch (JSONException ignored) {}
        putNote(c, h);
        return h;
    }

    // ---- tasks --------------------------------------------------------------

    /** Open tasks plus the ones finished today, open first. */
    static List<JSONObject> tasksToday(Context c) {
        String today = dayKey(System.currentTimeMillis());
        List<JSONObject> out = new ArrayList<>();
        for (JSONObject t : list(c, TASKS)) {
            if (!t.optBoolean("done") || today.equals(dayKey(t.optLong("doneAt")))) out.add(t);
        }
        Collections.sort(out, (a, b) -> {
            int d = Boolean.compare(a.optBoolean("done"), b.optBoolean("done"));
            if (d != 0) return d;
            return Long.compare(a.optLong("id"), b.optLong("id"));
        });
        return out;
    }

    /** Stands in for a handwritten task wherever words are needed (lists, AI). */
    static final String HAND_TASK = "Handwritten task";

    static void addTask(Context c, String text) { addTask(c, text, ""); }

    static long addTask(Context c, String text, String ink) {
        text = text.trim();
        boolean hand = Ink.has(ink);
        if (text.isEmpty() && !hand) return 0;
        if (text.isEmpty()) text = HAND_TASK;
        List<JSONObject> all = list(c, TASKS);
        JSONObject t = new JSONObject();
        try {
            t.put("id", newId());
            t.put("text", text);
            if (hand) t.put("ink", ink);
            t.put("done", false);
        } catch (JSONException ignored) {}
        all.add(t);
        save(c, TASKS, all);
        return t.optLong("id");
    }

    /** Sets a task's words (for handwriting read by the AI). */
    static void setTaskText(Context c, long id, String text) {
        synchronized (Store.class) {
            List<JSONObject> all = list(c, TASKS);
            for (JSONObject o : all) {
                if (o.optLong("id") == id) {
                    try { o.put("text", text); } catch (JSONException ignored) {}
                }
            }
            save(c, TASKS, all);
        }
    }

    static void toggleTask(Context c, long id) {
        List<JSONObject> all = list(c, TASKS);
        for (JSONObject t : all) {
            if (t.optLong("id") == id) {
                boolean done = !t.optBoolean("done");
                try {
                    t.put("done", done);
                    t.put("doneAt", done ? System.currentTimeMillis() : 0);
                } catch (JSONException ignored) {}
            }
        }
        save(c, TASKS, all);
    }

    static void deleteTask(Context c, long id) {
        List<JSONObject> all = list(c, TASKS);
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).optLong("id") == id) all.remove(i);
        // Old finished tasks are tidied away after a week.
        long weekAgo = System.currentTimeMillis() - 7L * 86400000L;
        for (int i = all.size() - 1; i >= 0; i--) {
            JSONObject t = all.get(i);
            if (t.optBoolean("done") && t.optLong("doneAt") < weekAgo) all.remove(i);
        }
        save(c, TASKS, all);
    }

    // ---- recent books -------------------------------------------------------

    static void addRecent(Context c, String uri, String title, String ext) {
        List<JSONObject> all = list(c, RECENT);
        for (int i = all.size() - 1; i >= 0; i--) if (uri.equals(all.get(i).optString("uri"))) all.remove(i);
        JSONObject o = new JSONObject();
        try {
            o.put("uri", uri);
            o.put("title", title);
            o.put("ext", ext);
            o.put("ts", System.currentTimeMillis());
        } catch (JSONException ignored) {}
        all.add(0, o);
        while (all.size() > 30) all.remove(all.size() - 1);
        save(c, RECENT, all);
    }

    static void removeRecent(Context c, String uri) {
        List<JSONObject> all = list(c, RECENT);
        for (int i = all.size() - 1; i >= 0; i--) if (uri.equals(all.get(i).optString("uri"))) all.remove(i);
        save(c, RECENT, all);
    }

    // ---- dates --------------------------------------------------------------

    static String dayKey(long t) {
        if (t <= 0) return "";
        Calendar k = Calendar.getInstance();
        k.setTimeInMillis(t);
        return String.format(Locale.ROOT, "%04d-%02d-%02d", k.get(Calendar.YEAR),
                k.get(Calendar.MONTH) + 1, k.get(Calendar.DAY_OF_MONTH));
    }

    static long startOfDay(long t) {
        Calendar k = Calendar.getInstance();
        k.setTimeInMillis(t);
        k.set(Calendar.HOUR_OF_DAY, 0);
        k.set(Calendar.MINUTE, 0);
        k.set(Calendar.SECOND, 0);
        k.set(Calendar.MILLISECOND, 0);
        return k.getTimeInMillis();
    }

    static String longDate(long t) {
        return android.text.format.DateFormat.format("EEEE d MMMM", t).toString();
    }

    static String shortDate(long t) {
        return android.text.format.DateFormat.format("d MMM yyyy", t).toString();
    }

    /** "just now", "2 h ago", "yesterday", "3 days ago", "12 Mar". */
    static String ago(long t) {
        long now = System.currentTimeMillis();
        long d = now - t;
        if (d < 60_000) return "just now";
        if (d < 3_600_000) return (d / 60_000) + " min ago";
        long days = (startOfDay(now) - startOfDay(t)) / 86_400_000L;
        if (days == 0) return (d / 3_600_000) + " h ago";
        if (days == 1) return "yesterday";
        if (days < 7) return days + " days ago";
        return android.text.format.DateFormat.format("d MMM", t).toString();
    }
}
