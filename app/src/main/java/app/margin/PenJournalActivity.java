package app.margin;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** A day's journal, written with the pen on pages you turn like paper. */
public class PenJournalActivity extends Activity {
    private Ui ui;
    private JSONObject note;
    private final List<String> pages = new ArrayList<>();
    private int page;
    private String template;
    private PenJournal.Page view;
    private TextView counter;
    private android.view.View penBtn, markerBtn, eraserBtn, undoBtn, redoBtn;
    private android.widget.PopupWindow popup;
    private boolean dirty;

    static void open(Activity a, long id) {
        a.startActivity(new Intent(a, PenJournalActivity.class).putExtra("id", id));
        a.overridePendingTransition(0, 0);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new Ui(this);
        ui.apply(this);
        note = Store.note(this, getIntent().getLongExtra("id", 0));
        if (note == null) { finish(); return; }
        template = note.optString("template", "");
        if (template.isEmpty()) template = PenJournal.template(this);
        JSONArray pa = note.optJSONArray("pages");
        if (pa != null) for (int i = 0; i < pa.length(); i++) pages.add(pa.optString(i));
        padPages();

        LinearLayout col = ui.col();
        col.setFitsSystemWindows(true);

        LinearLayout bar = ui.row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, ui.dp(8), 0, ui.dp(8));
        bar.addView(ui.link("‹ Done", v -> finish()), Ui.wrap());
        bar.addView(new android.widget.Space(this), Ui.weight(1));
        // The pen box: pen (tap again for colour and size), highlighter, eraser, undo, redo.
        penBtn = ui.iconButton(R.drawable.ic_nav_write, "Pen", v -> {
            if (view.tool() == PenJournal.Page.PEN) penMenu(v); else useTool(PenJournal.Page.PEN);
        });
        markerBtn = ui.iconButton(R.drawable.ic_marker, "Highlighter", v -> useTool(PenJournal.Page.MARKER));
        eraserBtn = ui.iconButton(R.drawable.ic_eraser, "Eraser", v -> useTool(PenJournal.Page.ERASER));
        undoBtn = ui.iconButton(R.drawable.ic_undo, "Undo", v -> { view.undo(); tools(); });
        redoBtn = ui.iconButton(R.drawable.ic_undo, "Redo", v -> { view.redo(); tools(); });
        ((android.widget.FrameLayout) redoBtn).getChildAt(0).setScaleX(-1);
        LinearLayout box = ui.row();
        box.setGravity(Gravity.CENTER_VERTICAL);
        for (android.view.View t : new android.view.View[]{penBtn, markerBtn, eraserBtn})
            box.addView(t, ui.margins(new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)), 0, 0, 6, 0));
        android.view.View gap = new android.view.View(this);
        gap.setBackgroundColor(ui.line);
        box.addView(gap, ui.margins(new LinearLayout.LayoutParams(Math.max(1, ui.dp(1)), ui.dp(26)), 4, 0, 10, 0));
        box.addView(undoBtn, ui.margins(new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)), 0, 0, 6, 0));
        box.addView(redoBtn, ui.margins(new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)), 0, 0, 10, 0));
        bar.addView(box, Ui.wrap());
        boolean roomy = getResources().getConfiguration().screenWidthDp >= 600;
        if (Ai.ready(this) && roomy) bar.addView(ui.link("To text", v -> toText()), ui.margins(Ui.wrap(), 0, 0, 10, 0));
        bar.addView(ui.link("More", v -> more()), Ui.wrap());
        col.addView(bar, Ui.fill());

        view = new PenJournal.Page(this, ui);
        view.setBackground(ui.box(ui.line, 1f, ui.bg, 10));
        view.setListener(new PenJournal.Page.Listener() {
            @Override public void changed() { dirty = true; if (undoBtn != null) tools(); }
            @Override public void swipe(int dir) { turn(dir); }
        });
        col.addView(view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout foot = ui.row();
        foot.setGravity(Gravity.CENTER_VERTICAL);
        foot.setPadding(0, ui.dp(8), 0, ui.dp(10));
        foot.addView(ui.link("‹", v -> turn(-1)), Ui.wrap());
        counter = ui.text("", 15, ui.sans, ui.muted);
        counter.setGravity(Gravity.CENTER);
        foot.addView(counter, Ui.weight(1));
        foot.addView(ui.link("+ Page", v -> addPage()), ui.margins(Ui.wrap(), 0, 0, 10, 0));
        foot.addView(ui.link("›", v -> turn(1)), Ui.wrap());
        col.addView(foot, Ui.fill());

        setContentView(ui.page(col, 900));
        show();
        tools();
    }

    private void show() {
        String date = page == 0 ? Store.longDate(note.optLong("created", System.currentTimeMillis())) : "";
        if (page == 0 && !note.optString("title").isEmpty()) date = note.optString("title");
        view.set(template, page, date, pages.get(page));
        if (undoBtn != null) tools();
        counter.setText("Page " + (page + 1) + " of " + pages.size() + " · " + PenJournal.name(template));
    }

    /** A template with a morning and an evening page starts with both. */
    private void padPages() {
        while (pages.size() < PenJournal.sections(template)) pages.add("");
    }

    @Override
    protected void onResume() {
        super.onResume();
        Ui.tuckNavigation(this);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) Ui.tuckNavigation(this);
    }

    private void keep() {
        pages.set(page, view.encode());
    }

    private void turn(int dir) {
        keep();
        int np = page + dir;
        if (np < 0 || np >= pages.size()) {
            if (np >= pages.size() && !view.isEmpty()) { addPage(); }
            return;
        }
        page = np;
        save();
        show();
    }

    private void addPage() {
        keep();
        pages.add("");
        page = pages.size() - 1;
        dirty = true;
        save();
        show();
    }

    private void useTool(int t) {
        view.setTool(t);
        tools();
    }

    /** Shows which tool is in hand, the pen's colour, and whether undo and redo can do anything. */
    private void tools() {
        int t = view.tool();
        int pen = Pens.pen(this);
        mark(penBtn, t == PenJournal.Page.PEN, Pens.colorValue(ui, Pens.color(pen)));
        mark(markerBtn, t == PenJournal.Page.MARKER, ui.fg);
        mark(eraserBtn, t == PenJournal.Page.ERASER, ui.fg);
        undoBtn.setAlpha(view.canUndo() ? 1f : 0.35f);
        redoBtn.setAlpha(view.canRedo() ? 1f : 0.35f);
    }

    private void mark(android.view.View b, boolean on, int tint) {
        b.setBackground(on ? ui.box(ui.fg, 1.5f, ui.soft, 22) : ui.box(ui.line, 1f, ui.bg, 22));
        android.widget.ImageView i = (android.widget.ImageView) ((android.widget.FrameLayout) b).getChildAt(0);
        i.setImageTintList(android.content.res.ColorStateList.valueOf(tint));
    }

    /** Colour and size, under the pen button. */
    private void penMenu(android.view.View anchor) {
        if (popup != null && popup.isShowing()) { popup.dismiss(); return; }
        LinearLayout panel = ui.col();
        panel.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(14));
        panel.setBackground(ui.box(ui.fg, 1.2f, ui.bg, 14));
        panel.addView(ui.label("Colour"));
        LinearLayout colours = ui.row();
        colours.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout sizes = ui.row();
        sizes.setGravity(Gravity.CENTER_VERTICAL);
        Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            int pen = Pens.pen(this);
            colours.removeAllViews();
            for (int i = 0; i < Pens.COLOR_NAMES.length; i++) {
                final int ci = i;
                colours.addView(swatch(Pens.colorValue(ui, i), 26, Pens.color(pen) == i, Pens.COLOR_NAMES[i], v -> {
                    Pens.setPen(this, Pens.make(ci, Pens.size(Pens.pen(this)), false));
                    fill[0].run();
                    tools();
                }), ui.margins(new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)), 0, 0, 4, 0));
            }
            sizes.removeAllViews();
            for (int k : Pens.SIZE_ORDER) {
                final int si = k;
                int d = k == 1 ? 8 : k == 0 ? 13 : 20;
                sizes.addView(swatch(Pens.colorValue(ui, Pens.color(pen)), d, Pens.size(pen) == k, Pens.SIZE_NAMES[k], v -> {
                    Pens.setPen(this, Pens.make(Pens.color(Pens.pen(this)), si, false));
                    fill[0].run();
                }), ui.margins(new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)), 0, 0, 4, 0));
            }
        };
        fill[0].run();
        panel.addView(colours, ui.margins(Ui.wrap(), 0, 6, 0, 0));
        panel.addView(ui.label("Size"), ui.margins(Ui.wrap(), 0, 10, 0, 0));
        panel.addView(sizes, ui.margins(Ui.wrap(), 0, 6, 0, 0));
        popup = new android.widget.PopupWindow(panel, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setOutsideTouchable(true);
        popup.setElevation(0);
        popup.showAsDropDown(anchor, 0, ui.dp(6));
    }

    /** A round swatch; the chosen one has a ring around it. */
    private android.view.View swatch(int color, int dotDp, boolean on, String name, android.view.View.OnClickListener l) {
        android.widget.FrameLayout f = new android.widget.FrameLayout(this);
        android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
        ring.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        ring.setColor(0);
        if (on) ring.setStroke(Math.max(2, ui.dp(2)), ui.fg);
        f.setBackground(ring);
        android.view.View dot = new android.view.View(this);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(color);
        dot.setBackground(g);
        f.addView(dot, new android.widget.FrameLayout.LayoutParams(ui.dp(dotDp), ui.dp(dotDp), Gravity.CENTER));
        f.setContentDescription(name);
        f.setClickable(true);
        f.setOnClickListener(l);
        return f;
    }

    private void more() {
        boolean textHere = Ai.ready(this) && getResources().getConfiguration().screenWidthDp < 600;
        String[] items = textHere
                ? new String[]{"Template: " + PenJournal.name(template), "Clear this page", "Delete this page", "Type instead", "Turn into text"}
                : new String[]{"Template: " + PenJournal.name(template), "Clear this page", "Delete this page", "Type instead"};
        ui.dialog().setItems(items, (d, w) -> {
            if (w == 4) { toText(); return; }
            switch (w) {
                case 0: pickTemplate(); break;
                case 1:
                    ui.dialog().setMessage("Clear everything on this page?")
                            .setPositiveButton("Clear", (x, y) -> view.clear()).setNegativeButton("Keep", null).show();
                    break;
                case 2:
                    if (pages.size() == 1) { view.clear(); break; }
                    ui.dialog().setMessage("Delete this page?").setPositiveButton("Delete", (x, y) -> {
                        pages.remove(page);
                        page = Math.max(0, page - 1);
                        dirty = true;
                        save();
                        show();
                    }).setNegativeButton("Keep", null).show();
                    break;
                default:
                    Store.prefs(this).edit().putBoolean("journalPen", false).apply();
                    save();
                    NoteActivity.openTyped(this, note.optLong("id"));
                    finish();
            }
        }).show();
    }

    private void pickTemplate() {
        String[] names = new String[PenJournal.TEMPLATES.length];
        for (int i = 0; i < names.length; i++) names[i] = PenJournal.name(PenJournal.TEMPLATES[i]);
        ui.dialog().setTitle("Journal template").setItems(names, (d, w) -> {
            template = PenJournal.TEMPLATES[w];
            Store.prefs(this).edit().putString("journalTemplate", template).apply();
            dirty = true;
            keep();
            padPages();
            save();
            show();
            Toast.makeText(this, PenJournal.about(template), Toast.LENGTH_LONG).show();
        }).show();
    }

    /** Sends the pages to your AI as pictures and keeps the text with the journal. */
    private void toText() {
        keep();
        save();
        List<Bitmap> pics = new ArrayList<>();
        int at = page;
        for (int i = 0; i < pages.size(); i++) {
            if (!Ink.has(pages.get(i))) continue;
            page = i;
            view.set(template, i, i == 0 ? Store.longDate(note.optLong("created", System.currentTimeMillis())) : "", pages.get(i));
            pics.add(view.picture());
        }
        page = at;
        show();
        if (pics.isEmpty()) {
            Toast.makeText(this, "Write something first", Toast.LENGTH_SHORT).show();
            return;
        }
        android.app.AlertDialog wait = ui.dialog().setMessage("Reading your handwriting…").setCancelable(false).show();
        String hint = "These are journal pages in order. " + (PenJournal.prompts(template).isEmpty() ? ""
                : "The printed prompts are:\n" + PenJournal.prompts(template)
                + "Write each prompt on its own line, then the handwritten answer under it. Skip prompts with no answer. ")
                + "Ignore the printed lines and dots.";
        new Thread(() -> {
            String text = null, err = null;
            try { text = Scribe.read(this, pics, hint); }
            catch (Exception e) { err = e.getMessage(); }
            final String t = text, er = err;
            runOnUiThread(() -> {
                wait.dismiss();
                if (t == null) {
                    ui.dialog().setTitle("Couldn't read it").setMessage(er).setPositiveButton("OK", null).show();
                    return;
                }
                ui.dialog().setTitle("Your journal as text").setMessage(t)
                        .setPositiveButton("Keep with the journal", (d, w) -> {
                            try {
                                note.put("body", t);
                                note.put("updated", System.currentTimeMillis());
                            } catch (JSONException ignored) {}
                            Store.putNote(this, note);
                            Toast.makeText(this, "Saved. It appears in Notes and in sync.", Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton("Close", null).show();
            });
        }).start();
    }

    private void save() {
        if (!dirty || note == null) return;
        try {
            JSONArray a = new JSONArray();
            for (String p : pages) a.put(p);
            note.put("pages", a);
            note.put("template", template);
            note.put("updated", System.currentTimeMillis());
        } catch (JSONException ignored) {}
        Store.putNote(this, note);
        dirty = false;
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (view != null) {
            keep();
            save();
        }
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(0, 0);
    }
}
