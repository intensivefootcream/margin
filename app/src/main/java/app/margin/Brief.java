package app.margin;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.format.DateFormat;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A few plain sentences about your day, under the date: what's fixed, what
 * matters, how it's going. Written by the AI you set up, from what Margin
 * already knows (intention, calendar, tasks, reading, focus). Refreshed only
 * when something changes, at most every half hour, so it costs very little.
 */
final class Brief {
    private Brief() {}

    private static final ExecutorService ONE = Executors.newSingleThreadExecutor();
    private static volatile boolean running;

    interface Done { void got(String text); }

    static boolean on(Context c) {
        return Ai.ready(c) && Store.prefs(c).getBoolean("dayBrief", true);
    }

    /** The last summary written today, or null. */
    static String cached(Context c) {
        SharedPreferences p = Store.prefs(c);
        if (!Store.dayKey(System.currentTimeMillis()).equals(p.getString("briefDay", ""))) return null;
        String t = p.getString("briefText", "");
        return t.isEmpty() ? null : t;
    }

    /** Writes a new summary in the background when the day has changed enough. */
    static void refresh(Context c, boolean force, Done done) {
        if (!on(c) || running) return;
        Context app = c.getApplicationContext();
        String facts = facts(app);
        SharedPreferences p = Store.prefs(app);
        long now = System.currentTimeMillis();
        String day = Store.dayKey(now);
        int hash = (facts.replaceAll("(?m)^It is .*$", "") + part(now)).hashCode();
        boolean same = day.equals(p.getString("briefDay", "")) && p.getInt("briefHash", 0) == hash;
        boolean fresh = now - p.getLong("briefAt", 0) < 30 * 60_000L;
        if (!force && (same || (fresh && cached(app) != null))) return;
        running = true;
        ONE.execute(() -> {
            try {
                List<String[]> msgs = new ArrayList<>();
                msgs.add(new String[]{"user", facts + "\n\n" + ASK});
                String text = Ai.clean(Ai.complete(app, Ai.SYSTEM, msgs)).replace('\n', ' ').replaceAll("\\s+", " ").trim();
                if (!text.isEmpty()) {
                    p.edit().putString("briefText", text).putString("briefDay", day)
                            .putInt("briefHash", hash).putLong("briefAt", System.currentTimeMillis()).apply();
                    if (done != null) done.got(text);
                }
            } catch (Exception ignored) {
                // Keep the last summary; Home simply doesn't change.
            } finally {
                running = false;
            }
        });
    }

    private static final String ASK = "Write a summary of my day for the top of my home screen. "
            + "3 or 4 short sentences, at most 70 words, plain English, warm and personal but never cheesy. "
            + "Speak to me as 'you'. Mention what is fixed in my calendar and when, what matters most, "
            + "how far I've got, and end with one gentle, concrete suggestion for the next hour or two. "
            + "No greeting, no lists, no emoji, no quotation marks.";

    private static String part(long now) {
        int h = Integer.parseInt(DateFormat.format("H", now).toString());
        return h < 12 ? "morning" : h < 17 ? "afternoon" : "evening";
    }

    /** Everything the summary may use, as plain text. */
    static String facts(Context c) {
        SharedPreferences p = Store.prefs(c);
        long now = System.currentTimeMillis();
        String day = Store.dayKey(now);
        StringBuilder sb = new StringBuilder();
        sb.append("It is ").append(DateFormat.getTimeFormat(c).format(new Date(now))).append(", ")
                .append(Store.longDate(now)).append(" (").append(part(now)).append(").\n");
        String intention = p.getString("intention_" + day, "");
        if (!intention.isEmpty()) sb.append("My intention today: ").append(intention).append("\n");
        List<Cal.Event> evs = Cal.today(c);
        if (!evs.isEmpty()) {
            sb.append("Calendar today:\n");
            for (Cal.Event e : evs) {
                sb.append("- ").append(e.allDay ? "all day"
                        : DateFormat.getTimeFormat(c).format(new Date(e.begin)) + "–" + DateFormat.getTimeFormat(c).format(new Date(e.end)))
                        .append(": ").append(e.title).append(e.end < now && !e.allDay ? " (done)" : "").append("\n");
            }
        }
        List<JSONObject> tasks = Store.tasksToday(c);
        if (!tasks.isEmpty()) {
            sb.append("Tasks:\n");
            for (JSONObject t : tasks) {
                String text = t.optString("text");
                if (Store.HAND_TASK.equals(text)) text = "(a handwritten task)";
                sb.append("- ").append(text).append(t.optBoolean("done") ? " (done)" : "").append("\n");
            }
        }
        List<JSONObject> rec = Store.list(c, Store.RECENT);
        if (!rec.isEmpty()) {
            sb.append("Reading: ").append(rec.get(0).optString("title"))
                    .append(", last opened ").append(Store.ago(rec.get(0).optLong("ts"))).append("\n");
        }
        int[] focus = Focus.stats(c);
        sb.append("Focus so far: ").append(focus[1]).append(" min in ").append(focus[0]).append(" sessions.\n");
        if (Usage.allowed(c)) {
            int[] u = Usage.today(c);
            sb.append("Minutes reading: ").append(u[0]).append(" of ").append(p.getInt("goalRead", 30))
                    .append(". Minutes writing: ").append(u[1]).append(" of ").append(p.getInt("goalWrite", 15)).append(".\n");
        }
        return sb.toString().trim();
    }
}
