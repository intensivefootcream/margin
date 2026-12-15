package app.margin;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Sample data for screenshots and tests. Only reachable in debug builds. */
final class Demo {
    private Demo() {}

    static void fill(android.content.Context c) {
        if (!BuildConfig.DEBUG) return;
        long now = System.currentTimeMillis();
        try {
            Store.prefs(c).edit()
                    .putString("intention_" + Store.dayKey(now), "Finish chapter four and outline the essay.")
                    .putBoolean("demoLibrary", true)
                    .putLong("libraryScanned", now)
                    .apply();
            JSONArray tasks = new JSONArray();
            String[] t = {"Morning pages", "Outline essay: three arguments", "Read 40 pages", "Email Jonas about the seminar"};
            for (int i = 0; i < t.length; i++) {
                tasks.put(new JSONObject().put("id", now * 1000 + i).put("text", t[i]).put("done", i == 0)
                        .put("doneAt", i == 0 ? now : 0));
            }
            Store.write(c, Store.TASKS, tasks);
            String[][] books = {{"Deep Work", "epub", "Nonfiction"}, {"Middlemarch", "epub", "Classics"},
                    {"Thinking, Fast and Slow", "pdf", "Psychology"}, {"The Overstory", "epub", "Novels"},
                    {"Meditations", "epub", "Classics"}, {"How to Take Smart Notes", "pdf", "Nonfiction"},
                    {"The Art of Learning", "mobi", "Nonfiction"}, {"A Room of One's Own", "epub", "Essays"},
                    {"The Name of the Rose", "epub", "Novels"}, {"Gödel, Escher, Bach", "pdf", "Science"},
                    {"Walden", "epub", "Classics"}, {"Bird by Bird", "epub", "Writing"}};
            JSONArray lib = new JSONArray(), recent = new JSONArray();
            for (int i = 0; i < books.length; i++) {
                String uri = "demo:book/" + i;
                lib.put(new JSONObject().put("uri", uri).put("title", books[i][0]).put("ext", books[i][1])
                        .put("folder", books[i][2]).put("modified", now - i * 86400000L).put("mime", ""));
                if (i < 5) recent.put(new JSONObject().put("uri", uri).put("title", books[i][0])
                        .put("ext", books[i][1]).put("ts", now - (i * 26 + 2) * 3600_000L));
            }
            Store.write(c, Store.LIBRARY, lib);
            Store.write(c, Store.RECENT, recent);
            JSONArray notes = new JSONArray();
            notes.put(Store.newNote("note", "Essay outline", "1. Attention is the scarce resource\n2. Depth needs boredom\n3. Tools shape habits"));
            notes.put(Store.newNote("highlights", "Highlights", "— 14 Dec 2026\n“The ability to perform deep work is becoming increasingly rare.”"));
            JSONObject j = Store.newNote("journal", Store.longDate(now), "Slow start, then two good hours with the essay.");
            j.put("day", Store.dayKey(now));
            notes.put(j);
            Store.write(c, Store.NOTES, notes);
            JSONArray focus = new JSONArray();
            int[] mins = {25, 50, 0, 45, 75, 25, 50};
            for (int i = 0; i < 7; i++) {
                if (mins[i] == 0) continue;
                focus.put(new JSONObject().put("start", Store.startOfDay(now) - (6 - i) * 86400000L + 9 * 3600_000L)
                        .put("minutes", mins[i]).put("kind", "read").put("what", "Reading").put("completed", true));
            }
            Store.write(c, Store.FOCUS, focus);
        } catch (JSONException ignored) {}
    }
}
