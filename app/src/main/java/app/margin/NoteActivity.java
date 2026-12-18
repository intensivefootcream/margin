package app.margin;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

/** A plain page to type on, with optional AI help. Saves itself. */
public class NoteActivity extends Activity {
    private Ui ui;
    private JSONObject note;
    private EditText title, body;
    private TextView status;
    private long resumedAt;
    private String bodyAtResume = "";

    /** Opens a note; a journal opens as pen pages when it has some or when the pen is the choice. */
    static void open(Activity a, long id) {
        JSONObject n = Store.note(a, id);
        if (n != null && "journal".equals(n.optString("kind"))
                && (n.optJSONArray("pages") != null || PenJournal.byPen(a))) {
            PenJournalActivity.open(a, id);
            return;
        }
        openTyped(a, id);
    }

    static void openTyped(Activity a, long id) {
        a.startActivity(new Intent(a, NoteActivity.class).putExtra("id", id));
        a.overridePendingTransition(0, 0);
    }

    static void newNote(Activity a, String kind) {
        JSONObject n = Store.newNote(kind, "", "");
        Store.putNote(a, n);
        open(a, n.optLong("id"));
    }

    static void journal(Activity a) { open(a, Store.journalToday(a).optLong("id")); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new Ui(this);
        ui.apply(this);
        note = Store.note(this, getIntent().getLongExtra("id", 0));
        if (note == null) {
            finish();
            return;
        }
        LinearLayout col = ui.col();
        col.setFitsSystemWindows(true);

        LinearLayout bar = ui.row();
        bar.addView(ui.link("‹ Done", v -> finish()), Ui.wrap());
        bar.addView(new android.widget.Space(this), Ui.weight(1));
        bar.addView(ui.link("✦ AI", v -> aiMenu()), ui.margins(Ui.wrap(), 0, 0, 18, 0));
        bar.addView(ui.link("More", v -> moreMenu()), Ui.wrap());
        col.addView(bar, Ui.fill());

        title = new EditText(this);
        title.setHint("journal".equals(note.optString("kind")) ? "" : "Title");
        title.setText(note.optString("title"));
        title.setTypeface(ui.serif);
        title.setTextColor(ui.fg);
        title.setHintTextColor(ui.muted);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30 * ui.scale);
        title.setBackground(null);
        title.setPadding(0, ui.dp(12), 0, ui.dp(8));
        title.setSingleLine(true);
        title.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        col.addView(title, Ui.fill());
        col.addView(ui.rule(1.5f));

        body = new EditText(this);
        body.setHint("journal".equals(note.optString("kind"))
                ? "How is today going? What did you read, think, notice?" : "Start writing…");
        body.setText(note.optString("body"));
        body.setTypeface(ui.serif);
        body.setTextColor(ui.fg);
        body.setHintTextColor(ui.muted);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20 * ui.scale);
        body.setLineSpacing(0, 1.35f);
        body.setBackground(null);
        body.setGravity(Gravity.TOP | Gravity.START);
        body.setPadding(0, ui.dp(16), 0, ui.dp(16));
        body.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        body.setVerticalScrollBarEnabled(false);
        body.setOverScrollMode(View.OVER_SCROLL_NEVER);
        col.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        status = ui.meta("");
        status.setPadding(0, ui.dp(6), 0, ui.dp(10));
        col.addView(status, Ui.fill());
        setContentView(ui.page(col, 760));
        updateStatus();
        if (note.optString("body").isEmpty()) {
            (note.optString("title").isEmpty() && !"journal".equals(note.optString("kind")) ? title : body).requestFocus();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Ui.tuckNavigation(this);
        resumedAt = System.currentTimeMillis();
        bodyAtResume = body == null ? "" : body.getText().toString();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (note == null) return;
        save();
        if (!body.getText().toString().equals(bodyAtResume)) {
            Usage.addWriting(this, System.currentTimeMillis() - resumedAt);
        }
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(0, 0);
    }

    private void save() {
        String t = title.getText().toString().trim(), b = body.getText().toString();
        if (t.isEmpty() && b.trim().isEmpty() && "note".equals(note.optString("kind"))) {
            Store.deleteNote(this, note.optLong("id"));
            return;
        }
        if (t.equals(note.optString("title")) && b.equals(note.optString("body"))) return;
        try {
            note.put("title", t);
            note.put("body", b);
            note.put("updated", System.currentTimeMillis());
        } catch (JSONException ignored) {}
        Store.putNote(this, note);
        updateStatus();
    }

    private void updateStatus() {
        String b = body.getText().toString().trim();
        int words = b.isEmpty() ? 0 : b.split("\\s+").length;
        String where = Sync.notionOn(this) && Sync.folder(this) != null ? "saved and copied to Notion and your folder"
                : Sync.notionOn(this) ? "saved and copied to Notion" : Sync.folder(this) != null ? "saved and copied to your folder"
                : "saved on this tablet";
        status.setText(words + (words == 1 ? " word" : " words") + " · " + where);
    }

    private String text() {
        String t = title.getText().toString().trim();
        return (t.isEmpty() ? "" : t + "\n\n") + body.getText().toString();
    }

    private void aiMenu() {
        if (body.getText().toString().trim().isEmpty()) {
            Toast.makeText(this, "Write something first", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] items = {"Tidy up the writing", "Summarise", "Find tasks", "Questions to think further",
                "Continue my thought", "Ask about this note…"};
        ui.dialog().setTitle("Ask " + Ai.name(Ai.provider(this))).setItems(items, (d, w) -> {
            String t = text();
            switch (w) {
                case 0:
                    AiRun.ask(this, ui, "Tidy up this note: fix spelling, grammar and structure, keep my voice and "
                            + "meaning, don't add new ideas. Reply with the tidied note only.\n\n" + t, a ->
                            AiRun.show(this, ui, "Tidied", a, "Replace", () -> {
                                body.setText(a);
                                save();
                            }, "Add below", () -> append(a)));
                    break;
                case 1:
                    AiRun.ask(this, ui, "Summarise this note in at most five short bullet points.\n\n" + t, a ->
                            AiRun.show(this, ui, "Summary", a, "Add below", () -> append("Summary\n" + a), null, null));
                    break;
                case 2:
                    AiRun.ask(this, ui, "List the concrete actions or to-dos in this note, one per line starting "
                            + "with '- '. If there are none, say so in one line.\n\n" + t, a -> {
                        List<String> tasks = Ai.bullets(a);
                        AiRun.show(this, ui, "Tasks", a, tasks.isEmpty() ? null : "Add to Tasks", () -> {
                            for (String s : tasks) Store.addTask(this, s);
                            Toast.makeText(this, tasks.size() + " added to Tasks", Toast.LENGTH_SHORT).show();
                        }, null, null);
                    });
                    break;
                case 3:
                    AiRun.ask(this, ui, "Ask me three to five short, thoughtful questions that would help me take "
                            + "this note further. Questions only.\n\n" + t, a ->
                            AiRun.show(this, ui, "Questions", a, "Add below", () -> append(a), null, null));
                    break;
                case 4:
                    AiRun.ask(this, ui, "Suggest how this note could continue, in my voice, in one short paragraph. "
                            + "Reply with that paragraph only.\n\n" + t, a ->
                            AiRun.show(this, ui, "A possible next paragraph", a, "Add below", () -> append(a), null, null));
                    break;
                default:
                    EditText e = ui.field("Your question", true);
                    LinearLayout f = ui.col();
                    f.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(18));
                    f.addView(e);
                    ui.dialog().setTitle("Ask about this note").setView(f)
                            .setPositiveButton("Ask", (x, y) -> AiRun.ask(this, ui, e.getText().toString()
                                    + "\n\nThe note:\n" + t, a ->
                                    AiRun.show(this, ui, "Answer", a, "Add below", () -> append(a), null, null)))
                            .setNegativeButton("Cancel", null).show();
            }
        }).show();
    }

    private void append(String s) {
        String b = body.getText().toString();
        body.setText(b.trim().isEmpty() ? s : b.replaceAll("\\s+$", "") + "\n\n" + s);
        save();
    }

    private void moreMenu() {
        boolean pinned = note.optBoolean("pinned");
        boolean journal = "journal".equals(note.optString("kind"));
        String[] items = journal
                ? new String[]{pinned ? "Unpin" : "Pin to top", "Send to Keep or another app", "Delete", "Write with the pen"}
                : new String[]{pinned ? "Unpin" : "Pin to top", "Send to Keep or another app", "Delete"};
        ui.dialog().setItems(items, (d, w) -> {
            if (w == 3) {
                save();
                Store.prefs(this).edit().putBoolean("journalPen", true).apply();
                PenJournalActivity.open(this, note.optLong("id"));
                finish();
            } else if (w == 0) {
                try { note.put("pinned", !pinned); } catch (JSONException ignored) {}
                save();
                Store.putNote(this, note);
            } else if (w == 1) {
                save();
                Intent s = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text());
                startActivity(Intent.createChooser(s, "Send note to"));
            } else {
                ui.dialog().setMessage("Delete this note? This can't be undone.")
                        .setPositiveButton("Delete", (x, y) -> {
                            Store.deleteNote(this, note.optLong("id"));
                            note = null;
                            finish();
                        }).setNegativeButton("Keep", null).show();
            }
        }).show();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) Ui.tuckNavigation(this);
    }
}
