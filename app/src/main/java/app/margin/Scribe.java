package app.margin;

import android.content.Context;
import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Turns handwriting into text with the AI provider the person set up, so
 * handwritten tasks reach Plan my day, the day summary and search.
 * Off when AI isn't set up, or when the person switches it off.
 */
final class Scribe {
    private Scribe() {}

    private static final ExecutorService ONE = Executors.newSingleThreadExecutor();

    static final String PROMPT = "Transcribe the handwriting in the picture exactly, in its language. "
            + "Keep the words as written, fix nothing, add nothing. Reply with the text only. "
            + "If a word is unreadable, write [?].";

    static boolean on(Context c) {
        return Ai.ready(c) && Store.prefs(c).getBoolean("aiHandwriting", true);
    }

    /** Reads pictures of handwriting. Blocking. */
    static String read(Context c, List<Bitmap> pics, String extra) throws Ai.AiException {
        List<String[]> msgs = new ArrayList<>();
        String[] m = new String[2 + pics.size()];
        m[0] = "user";
        m[1] = extra == null ? PROMPT : PROMPT + "\n" + extra;
        for (int i = 0; i < pics.size(); i++) m[2 + i] = Ink.jpeg64(pics.get(i));
        msgs.add(m);
        return Ai.clean(Ai.complete(c, "You read handwriting from e-ink tablet pages.", msgs)).trim();
    }

    /** In the background: gives a handwritten task its words. */
    static void task(Context c, long id, String ink, Runnable done) {
        if (!on(c) || !Ink.has(ink)) return;
        Context app = c.getApplicationContext();
        ONE.execute(() -> {
            try {
                List<Bitmap> one = new ArrayList<>();
                one.add(Ink.render(ink, 120));
                String text = read(app, one, "It is one short to-do item.");
                text = text.replace('\n', ' ').trim();
                if (text.isEmpty()) return;
                Store.setTaskText(app, id, text);
                if (done != null) done.run();
            } catch (Exception ignored) {}
        });
    }

    /** In the background: gives a handwritten intention its words. */
    static void intention(Context c, String day, String ink) {
        if (!on(c) || !Ink.has(ink)) return;
        Context app = c.getApplicationContext();
        ONE.execute(() -> {
            try {
                List<Bitmap> one = new ArrayList<>();
                one.add(Ink.render(ink, 120));
                String text = read(app, one, "It is one line: an intention for the day.").replace('\n', ' ').trim();
                if (!text.isEmpty()) Store.prefs(app).edit().putString("intention_" + day, text).apply();
            } catch (Exception ignored) {}
        });
    }
}
