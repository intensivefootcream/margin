package app.margin;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * "Ask Margin" from any app: select text (or share it) while reading, then
 * explain, define, summarise, translate, or save it as a highlight.
 */
public class AskActivity extends Activity {
    private Ui ui;
    private String text = "";
    private LinearLayout answerBox;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new Ui(this);
        ui.apply(this);
        Intent i = getIntent();
        CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
        if (t == null) t = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        text = t == null ? "" : t.toString().trim();
        if (text.isEmpty()) {
            finish();
            return;
        }

        ScrollView sv = ui.scroll();
        LinearLayout col = ui.col();
        col.setPadding(0, ui.dp(8), 0, ui.dp(24));
        sv.addView(col);
        sv.setFitsSystemWindows(true);

        LinearLayout bar = ui.row();
        bar.addView(ui.title("Ask Margin"), Ui.weight(1));
        bar.addView(ui.link("Close", v -> finish()), Ui.wrap());
        col.addView(bar, Ui.fill());

        TextView q = ui.text("“" + (text.length() > 600 ? text.substring(0, 600) + "…" : text) + "”", 19,
                ui.serifItalic, ui.fg);
        q.setLineSpacing(0, 1.25f);
        q.setPadding(ui.dp(16), ui.dp(4), 0, ui.dp(4));
        LinearLayout quote = ui.row();
        View mark = new View(this);
        mark.setBackgroundColor(ui.accent);
        quote.addView(mark, new LinearLayout.LayoutParams(ui.dp(3), ViewGroup.LayoutParams.MATCH_PARENT));
        quote.addView(q, Ui.weight(1));
        ui.add(col, quote, 14);

        boolean ready = Ai.ready(this);
        boolean shortText = text.split("\\s+").length <= 3;
        String lang = Locale.getDefault().getDisplayLanguage(Locale.ENGLISH);
        LinearLayout r1 = ui.row(), r2 = ui.row(), r3 = ui.row();
        r1.addView(ui.button(shortText ? "Define" : "Explain", v -> run(shortText
                ? "Define this word or phrase briefly as a good dictionary would, then give one example sentence: "
                : "Explain this passage simply, in a few sentences, as if to a curious reader: ")),
                ui.margins(Ui.weight(1), 0, 0, 6, 0));
        r1.addView(ui.button("Summarise", v -> run("Summarise this in at most four short bullet points: ")),
                ui.margins(Ui.weight(1), 6, 0, 0, 0));
        r2.addView(ui.button("Translate", v -> run("Translate this into " + lang
                + " (if it is already " + lang + ", into English). Reply with the translation only: ")),
                ui.margins(Ui.weight(1), 0, 0, 6, 0));
        r2.addView(ui.button("Questions", v -> run("Give me three questions that would deepen my understanding of this: ")),
                ui.margins(Ui.weight(1), 6, 0, 0, 0));
        r3.addView(ui.solid("Save as highlight", v -> {
            Store.appendToHighlights(this, "“" + text + "”");
            Toast.makeText(this, "Saved to Highlights in Write", Toast.LENGTH_SHORT).show();
            finish();
        }), ui.margins(Ui.weight(1), 0, 0, 6, 0));
        r3.addView(ui.button("Ask…", v -> custom()), ui.margins(Ui.weight(1), 6, 0, 0, 0));
        if (ready) {
            ui.add(col, r1, 22);
            ui.add(col, r2, 10);
        }
        ui.add(col, r3, 10);
        if (!ready) {
            ui.add(col, ui.meta("Set up AI in Margin settings to explain, define, summarise and translate "
                    + "selected text."), 14);
            ui.add(col, ui.link("Set up AI", v -> SettingsActivity.open(this, "ai")), 4);
            r3.getChildAt(1).setVisibility(View.GONE);
        }
        answerBox = ui.col();
        ui.add(col, answerBox, 18);
        setContentView(ui.page(sv, 680));
    }

    private void run(String instruction) {
        AiRun.ask(this, ui, instruction + "\n\n" + text, this::showAnswer);
    }

    private void custom() {
        EditText e = ui.field("Your question about this text", true);
        LinearLayout f = ui.col();
        f.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(18));
        f.addView(e);
        ui.dialog().setTitle("Ask").setView(f)
                .setPositiveButton("Ask", (d, w) -> AiRun.ask(this, ui, e.getText().toString()
                        + "\n\nThe text:\n" + text, this::showAnswer))
                .setNegativeButton("Cancel", null).show();
    }

    private void showAnswer(String a) {
        answerBox.removeAllViews();
        answerBox.addView(ui.rule(1));
        ui.add(answerBox, ui.label("Margin"), 14);
        TextView t = ui.body(a);
        t.setTextIsSelectable(true);
        ui.add(answerBox, t, 6);
        LinearLayout acts = ui.row();
        acts.addView(ui.link("Save with the quote", v -> {
            Store.appendToHighlights(this, "“" + text + "”\n" + a);
            Toast.makeText(this, "Saved to Highlights in Write", Toast.LENGTH_SHORT).show();
        }), Ui.wrap());
        acts.addView(ui.link("Copy", v -> AiRun.copy(this, a)), ui.margins(Ui.wrap(), 18, 0, 0, 0));
        acts.addView(new android.widget.Space(this), Ui.weight(1));
        acts.addView(ui.link("Done", v -> finish()), Ui.wrap());
        ui.add(answerBox, acts, 12);
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(0, 0);
    }
}
