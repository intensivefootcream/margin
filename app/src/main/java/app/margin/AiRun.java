package app.margin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Runs one AI request off the main thread with a calm "thinking" dialog. */
final class AiRun {
    interface Done { void ok(String answer); }

    private AiRun() {}

    static void ask(Activity a, Ui ui, String prompt, Done done) {
        List<String[]> m = new ArrayList<>();
        m.add(new String[]{"user", prompt});
        ask(a, ui, m, done);
    }

    static void ask(Activity a, Ui ui, List<String[]> messages, Done done) {
        if (!Ai.ready(a)) {
            ui.dialog().setTitle("AI isn't set up yet")
                    .setMessage("Add your own key for Claude, OpenAI, Gemini or OpenRouter, or point Margin "
                            + "at a model on your own computer.")
                    .setPositiveButton("Set up", (d, w) -> SettingsActivity.open(a, "ai"))
                    .setNegativeButton("Not now", null).show();
            return;
        }
        final boolean[] cancelled = {false};
        TextView msg = ui.body("Asking " + Ai.name(Ai.provider(a)) + "…");
        msg.setPadding(ui.dp(24), ui.dp(24), ui.dp(24), ui.dp(8));
        AlertDialog wait = ui.dialog().setView(msg)
                .setNegativeButton("Cancel", (d, w) -> cancelled[0] = true)
                .setCancelable(false).show();
        final String system = Ai.SYSTEM + "\nToday is " + Store.longDate(System.currentTimeMillis()) + ".";
        new Thread(() -> {
            String answer = null, error = null;
            try {
                answer = Ai.clean(Ai.complete(a, system, messages));
                if (answer.isEmpty()) error = "The model returned an empty answer.";
            } catch (Ai.AiException e) {
                error = e.getMessage();
            }
            final String fa = answer, fe = error;
            a.runOnUiThread(() -> {
                if (cancelled[0] || a.isFinishing() || a.isDestroyed()) return;
                try { wait.dismiss(); } catch (IllegalArgumentException ignored) {}
                if (fe != null) {
                    ui.dialog().setTitle("Couldn't get an answer").setMessage(fe)
                            .setPositiveButton("OK", null).show();
                } else {
                    done.ok(fa);
                }
            });
        }, "margin-ai").start();
    }

    /** Shows an answer with up to three actions; the dialog scrolls in page-sized steps. */
    static AlertDialog show(Activity a, Ui ui, String title, String text,
                            String b1, Runnable r1, String b2, Runnable r2) {
        ScrollView sv = ui.scroll();
        LinearLayout box = ui.col();
        box.setPadding(ui.dp(24), ui.dp(8), ui.dp(24), ui.dp(16));
        TextView t = ui.body(text);
        t.setTextIsSelectable(true);
        box.addView(t, Ui.fill());
        sv.addView(box);
        AlertDialog.Builder b = ui.dialog().setTitle(title).setView(sv);
        if (b1 != null) b.setPositiveButton(b1, (d, w) -> r1.run());
        if (b2 != null) b.setNeutralButton(b2, (d, w) -> r2.run());
        b.setNegativeButton("Copy", (d, w) -> copy(a, text));
        return b.show();
    }

    static void copy(Activity a, String text) {
        ClipboardManager cm = a.getSystemService(ClipboardManager.class);
        cm.setPrimaryClip(ClipData.newPlainText("Margin", text));
        Toast.makeText(a, "Copied", Toast.LENGTH_SHORT).show();
    }
}
