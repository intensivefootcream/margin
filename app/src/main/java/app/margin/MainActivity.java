package app.margin;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.graphics.Paint;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The launcher: six quiet pages instead of an icon grid.
 * Home (today), Read (your books), Write (notes and journal), Focus (one thing
 * at a time), Ask (AI with your own key) and Apps (a plain list).
 */
public class MainActivity extends Activity {
    static final String HOME = "home", READ = "read", WRITE = "write", FOCUS = "focus", ASK = "ask", APPS = "apps";
    private static final String[] TABS = {HOME, READ, WRITE, FOCUS, ASK, APPS};
    private static final int REQ_FOLDER = 10, REQ_HOME_ROLE = 11;

    private Ui ui;
    private String tab = HOME;
    private FrameLayout content;
    private Pager<?> pager;
    private TextView clock, battery, focusLeft;
    private final Handler main = new Handler(Looper.getMainLooper());

    // Ask page state survives page switches.
    private final List<String[]> chat = new ArrayList<>();
    private String draft = "";
    private String readSort = "recent", readQuery = "", appQuery = "";
    private boolean scanning = false;

    private final BroadcastReceiver tick = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(i.getAction())) {
                showBattery(i);
                return;
            }
            updateClock();
            if (FOCUS.equals(tab) || HOME.equals(tab)) {
                boolean was = focusLeft != null;
                boolean now = Focus.active(MainActivity.this);
                if (was != now) render(); else if (focusLeft != null) updateFocusLeft();
            }
        }
    };

    private final LauncherApps.Callback appsChanged = new LauncherApps.Callback() {
        @Override public void onPackageRemoved(String p, UserHandle u) { refreshApps(); }
        @Override public void onPackageAdded(String p, UserHandle u) { refreshApps(); }
        @Override public void onPackageChanged(String p, UserHandle u) { refreshApps(); }
        @Override public void onPackagesAvailable(String[] p, UserHandle u, boolean r) { refreshApps(); }
        @Override public void onPackagesUnavailable(String[] p, UserHandle u, boolean r) { refreshApps(); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (b != null) tab = b.getString("tab", HOME);
        getSystemService(LauncherApps.class).registerCallback(appsChanged, main);
        if (Build.VERSION.SDK_INT >= 33) {
            // Back goes to the Home page; on Home it does nothing (this is the home screen).
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, () -> {
                        if (!HOME.equals(tab)) go(HOME);
                    });
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("tab", tab);
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        f.addAction(Intent.ACTION_DATE_CHANGED);
        f.addAction(Intent.ACTION_BATTERY_CHANGED);
        registerReceiver(tick, f);
        build();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(tick); } catch (IllegalArgumentException ignored) {}
    }

    @Override
    protected void onDestroy() {
        getSystemService(LauncherApps.class).unregisterCallback(appsChanged);
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Pressing Home while already on Margin returns to the Home page.
        if (Intent.ACTION_MAIN.equals(intent.getAction()) && !HOME.equals(tab)) {
            tab = HOME;
            if (content != null) build();
        }
    }

    @Override
    public void onBackPressed() {
        if (!HOME.equals(tab)) {
            go(HOME);
        }
        // On Home, Back does nothing: this is the home screen.
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN && pager != null) {
            int k = e.getKeyCode();
            if (k == KeyEvent.KEYCODE_PAGE_DOWN || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (pager.turn(1)) return true;
            } else if (k == KeyEvent.KEYCODE_PAGE_UP || k == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (pager.turn(-1)) return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    // ---- frame --------------------------------------------------------------

    private void build() {
        ui = new Ui(this);
        ui.apply(this);
        LinearLayout root = ui.col();
        root.setFitsSystemWindows(true);
        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(ui.rule(1));
        root.addView(nav(), Ui.fill());
        setContentView(root);
        render();
    }

    private View nav() {
        LinearLayout bar = ui.row();
        bar.setPadding(ui.dp(8), 0, ui.dp(8), 0);
        String[] names = {"Home", "Read", "Write", "Focus", "Ask", "Apps"};
        for (int i = 0; i < TABS.length; i++) {
            final String t = TABS[i];
            boolean on = t.equals(tab);
            LinearLayout cell = ui.col();
            cell.setGravity(Gravity.CENTER);
            TextView l = ui.text(names[i], 15.5f, on ? ui.sansBold : ui.sans, on ? ui.fg : ui.muted);
            l.setGravity(Gravity.CENTER);
            cell.addView(l, Ui.wrap());
            View mark = new View(this);
            mark.setBackgroundColor(on ? ui.accent : 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.dp(28), ui.dp(3));
            lp.topMargin = ui.dp(6);
            cell.addView(mark, lp);
            cell.setPadding(0, ui.dp(12), 0, ui.dp(10));
            cell.setMinimumHeight(ui.dp(60));
            ui.press(cell);
            cell.setOnClickListener(v -> go(t));
            bar.addView(cell, Ui.weight(1));
        }
        return bar;
    }

    void go(String t) {
        if (APPS.equals(t) && Focus.active(this) && !Store.prefs(this).getBoolean("focusAppsOk", false)) {
            gateApps();
            return;
        }
        tab = t;
        build();
        if (Store.prefs(this).getBoolean("cleanOnPage", false)) Ui.cleanScreen(this);
    }

    private void render() {
        pager = null;
        clock = battery = focusLeft = null;
        content.removeAllViews();
        View v;
        switch (tab) {
            case READ: v = readPage(); break;
            case WRITE: v = writePage(); break;
            case FOCUS: v = focusPage(); break;
            case ASK: v = askPage(); break;
            case APPS: v = appsPage(); break;
            default: v = homePage();
        }
        content.addView(ui.page(v, 680));
    }

    /** Title row shared by every page; tapping it cleans e-ink ghosting. */
    private LinearLayout header(String title, View right) {
        LinearLayout h = ui.row();
        h.setPadding(0, ui.dp(20), 0, ui.dp(10));
        TextView t = ui.title(title);
        h.addView(t, Ui.weight(1));
        if (right != null) h.addView(right, Ui.wrap());
        t.setOnClickListener(v -> Ui.cleanScreen(this));
        t.setOnLongClickListener(v -> { SettingsActivity.open(this, null); return true; });
        return h;
    }

    // ---- home ---------------------------------------------------------------

    private View homePage() {
        ScrollView sv = ui.scroll();
        LinearLayout col = ui.col();
        col.setPadding(0, 0, 0, ui.dp(24));
        sv.addView(col);
        long now = System.currentTimeMillis();

        // Date and time, like the top of a diary page.
        LinearLayout head = ui.row();
        head.setGravity(Gravity.BOTTOM);
        head.setPadding(0, ui.dp(24), 0, ui.dp(12));
        LinearLayout left = ui.col();
        left.addView(ui.label(DateFormat.format("EEEE", now)), Ui.wrap());
        TextView date = ui.title(DateFormat.format("d MMMM", now));
        date.setTextSize(40 * ui.scale);
        left.addView(date, Ui.wrap());
        head.addView(left, Ui.weight(1));
        LinearLayout right = ui.col();
        right.setGravity(Gravity.END);
        clock = ui.text("", 30, ui.serif, ui.fg);
        clock.setGravity(Gravity.END);
        battery = ui.meta("");
        battery.setGravity(Gravity.END);
        right.addView(clock, Ui.wrap());
        right.addView(battery, Ui.wrap());
        head.addView(right, Ui.wrap());
        head.setOnClickListener(v -> Ui.cleanScreen(this));
        head.setOnLongClickListener(v -> { SettingsActivity.open(this, null); return true; });
        col.addView(head, Ui.fill());
        col.addView(ui.rule(2));
        updateClock();
        Intent bat = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (bat != null) showBattery(bat);

        if (!isHome()) {
            TextView set = ui.link("Make Margin your home screen", v -> askForHome());
            ui.add(col, set, 10);
        }

        // Intention for the day.
        ui.add(col, ui.label("Today's intention"), 22);
        String intent = Store.prefs(this).getString("intention_" + Store.dayKey(now), "");
        TextView it = ui.text(intent.isEmpty() ? "What matters most today? Tap to write it." : intent,
                intent.isEmpty() ? 19 : 23, ui.serifItalic, intent.isEmpty() ? ui.muted : ui.fg);
        it.setLineSpacing(0, 1.2f);
        it.setPadding(0, ui.dp(6), 0, ui.dp(6));
        ui.press(it);
        it.setOnClickListener(v -> editIntention());
        ui.add(col, it, 2);

        // Focus in progress.
        if (Focus.active(this)) {
            LinearLayout f = ui.row();
            f.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
            ui.press(f, ui.box(ui.accent, 2, ui.bg, 6));
            TextView ft = ui.text("Focusing on " + Focus.what(this), 17, ui.sansBold, ui.fg);
            focusLeft = ui.text("", 17, ui.serif, ui.accent);
            f.addView(ft, Ui.weight(1));
            f.addView(focusLeft, Ui.wrap());
            f.setOnClickListener(v -> go(FOCUS));
            updateFocusLeft();
            ui.add(col, f, 16);
        }

        // Read / write / focus today.
        ui.add(col, ui.label("Today so far"), 26);
        ui.add(col, progress(), 8);

        // Continue reading.
        List<JSONObject> recent = Store.list(this, Store.RECENT);
        LinearLayout rh = ui.row();
        rh.addView(ui.label("Continue reading"), Ui.weight(1));
        rh.addView(ui.link("Library", v -> go(READ)), Ui.wrap());
        ui.add(col, rh, 20);
        if (recent.isEmpty()) {
            TextView none = ui.body("Books you open from Read appear here.");
            none.setTextColor(ui.muted);
            ui.add(col, none, 4);
        } else {
            for (int i = 0; i < Math.min(3, recent.size()); i++) ui.add(col, bookRow(recent.get(i), true), 0);
        }

        // Tasks.
        LinearLayout th = ui.row();
        th.addView(ui.label("Today"), Ui.weight(1));
        th.addView(ui.link("+ Add", v -> addTask()), Ui.wrap());
        ui.add(col, th, 20);
        List<JSONObject> tasks = Store.tasksToday(this);
        int shown = Math.min(tasks.size(), 7);
        for (int i = 0; i < shown; i++) ui.add(col, taskRow(tasks.get(i)), 0);
        if (tasks.isEmpty()) {
            TextView none = ui.body("No tasks. Tap + Add, or let Ask plan your day.");
            none.setTextColor(ui.muted);
            none.setOnClickListener(v -> addTask());
            ui.add(col, none, 4);
        } else if (tasks.size() > shown) {
            ui.add(col, ui.link("All " + tasks.size() + " tasks", v -> allTasks()), 0);
        }

        // The four things you do most.
        LinearLayout acts = ui.row();
        String hw = Apps.rolePkg(this, Apps.NOTES);
        acts.addView(ui.button("Handwrite", v -> openNotesApp()), ui.margins(Ui.weight(1), 0, 0, 6, 0));
        acts.addView(ui.button("Type", v -> NoteActivity.newNote(this, "note")), ui.margins(Ui.weight(1), 6, 0, 6, 0));
        acts.addView(ui.button("Journal", v -> NoteActivity.journal(this)), ui.margins(Ui.weight(1), 6, 0, 6, 0));
        acts.addView(ui.button("Focus", v -> go(FOCUS)), ui.margins(Ui.weight(1), 6, 0, 0, 0));
        if (hw == null) acts.getChildAt(0).setAlpha(0.5f);
        ui.add(col, acts, 28);

        // Shelf of pinned apps, as words.
        List<String> pins = Apps.pinned(this);
        LinearLayout ph = ui.row();
        ph.addView(ui.label("Shelf"), Ui.weight(1));
        ph.addView(ui.link("Edit", v -> go(APPS)), Ui.wrap());
        ui.add(col, ph, 26);
        if (pins.isEmpty()) {
            TextView none = ui.meta("Long-press any app in Apps to put it here.");
            ui.add(col, none, 4);
        }
        LinearLayout r = null;
        for (int i = 0; i < pins.size(); i++) {
            if (i % 4 == 0) {
                r = ui.row();
                ui.add(col, r, 0);
            }
            final String p = pins.get(i);
            TextView a = ui.text(Apps.label(this, p), 16.5f, ui.serif, ui.fg);
            a.setGravity(Gravity.CENTER_VERTICAL);
            a.setSingleLine(true);
            a.setEllipsize(TextUtils.TruncateAt.END);
            a.setMinHeight(ui.dp(52));
            a.setPadding(ui.dp(2), 0, ui.dp(6), 0);
            ui.press(a);
            a.setOnClickListener(v -> openApp(p));
            r.addView(a, Ui.weight(1));
        }
        if (r != null) while (r.getChildCount() < 4) r.addView(new View(this), Ui.weight(1));
        return sv;
    }

    private View progress() {
        SharedPreferences p = Store.prefs(this);
        int goalRead = p.getInt("goalRead", 30), goalWrite = p.getInt("goalWrite", 15);
        int[] focus = Focus.stats(this);
        LinearLayout row = ui.row();
        if (Usage.allowed(this)) {
            int[] u = Usage.today(this);
            row.addView(meter("Read", u[0], goalRead), ui.margins(Ui.weight(1), 0, 0, 10, 0));
            row.addView(meter("Write", u[1], goalWrite), ui.margins(Ui.weight(1), 10, 0, 10, 0));
        } else {
            LinearLayout cta = ui.col();
            TextView t = ui.text("Count minutes read and written", 15.5f, ui.sansBold, ui.fg);
            TextView m = ui.meta("Needs Usage access. Stays on this tablet.");
            cta.addView(t);
            cta.addView(m);
            cta.setPadding(0, ui.dp(4), ui.dp(10), ui.dp(4));
            ui.press(cta);
            cta.setOnClickListener(v -> {
                try { startActivity(Usage.settingsIntent(this)); }
                catch (Exception e) { startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); }
            });
            row.addView(cta, Ui.weight(2));
        }
        LinearLayout f = ui.col();
        f.addView(ui.text(focus[1] + " min", 22, ui.serif, ui.fg));
        f.addView(ui.meta(focus[0] == 1 ? "1 focus session" : focus[0] + " focus sessions"));
        f.setPadding(ui.dp(10), 0, 0, 0);
        row.addView(f, Ui.weight(1));
        return row;
    }

    private View meter(String name, int value, int goal) {
        LinearLayout m = ui.col();
        LinearLayout top = ui.row();
        top.setGravity(Gravity.BOTTOM);
        top.addView(ui.text(value + "", 22, ui.serif, ui.fg));
        top.addView(ui.meta("  / " + goal + " min"));
        m.addView(top);
        LinearLayout bar = ui.row();
        bar.setBackground(ui.box(ui.fg, 1, ui.bg, 0));
        bar.setPadding(ui.dp(2), ui.dp(2), ui.dp(2), ui.dp(2));
        float frac = goal <= 0 ? 0 : Math.min(1f, value / (float) goal);
        View fill = new View(this);
        fill.setBackgroundColor(frac >= 1f ? ui.accent : ui.fg);
        bar.addView(fill, new LinearLayout.LayoutParams(0, ui.dp(5), frac));
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, ui.dp(5), 1f - frac));
        LinearLayout.LayoutParams lp = Ui.fill();
        lp.topMargin = ui.dp(4);
        m.addView(bar, lp);
        m.addView(ui.meta(name + (frac >= 1f ? " · goal met" : "")));
        return m;
    }

    private View bookRow(JSONObject b, boolean recent) {
        LinearLayout r = ui.col();
        r.setPadding(0, ui.dp(10), 0, ui.dp(10));
        TextView t = ui.text(b.optString("title"), 19, ui.serif, ui.fg);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(t, Ui.fill());
        String ext = b.optString("ext").toUpperCase(Locale.ROOT);
        String meta = recent ? ext + " · opened " + Store.ago(b.optLong("ts"))
                : ext + (b.optString("folder").isEmpty() ? "" : " · " + b.optString("folder"));
        TextView m = ui.meta(meta);
        m.setSingleLine(true);
        m.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(m, Ui.fill());
        ui.press(r);
        r.setOnClickListener(v -> Library.open(this, b.optString("uri"), b.optString("title"),
                b.optString("ext"), b.optString("mime")));
        if (recent) {
            r.setOnLongClickListener(v -> {
                ui.dialog().setTitle(b.optString("title"))
                        .setItems(new String[]{"Remove from Continue reading"}, (d, w) -> {
                            Store.removeRecent(this, b.optString("uri"));
                            render();
                        }).show();
                return true;
            });
        }
        return r;
    }

    private View taskRow(JSONObject t) {
        boolean done = t.optBoolean("done");
        LinearLayout r = ui.row();
        r.setMinimumHeight(ui.dp(50));
        TextView box = ui.text(done ? "✓" : "", 15, ui.sansBold, ui.bg);
        box.setGravity(Gravity.CENTER);
        box.setBackground(ui.box(ui.fg, 1.6f, done ? ui.fg : ui.bg, 3));
        r.addView(box, new LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)));
        TextView tx = ui.text(t.optString("text"), 18, ui.serif, done ? ui.muted : ui.fg);
        if (done) tx.setPaintFlags(tx.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        tx.setPadding(ui.dp(14), ui.dp(8), 0, ui.dp(8));
        r.addView(tx, Ui.weight(1));
        ui.press(r);
        long id = t.optLong("id");
        r.setOnClickListener(v -> { Store.toggleTask(this, id); render(); });
        r.setOnLongClickListener(v -> {
            ui.dialog().setTitle(t.optString("text"))
                    .setItems(new String[]{"Edit", "Delete"}, (d, w) -> {
                        if (w == 0) editTask(t);
                        else { Store.deleteTask(this, id); render(); }
                    }).show();
            return true;
        });
        return r;
    }

    private void editIntention() {
        String key = "intention_" + Store.dayKey(System.currentTimeMillis());
        EditText e = ui.field("One sentence", false);
        e.setText(Store.prefs(this).getString(key, ""));
        e.setSelection(e.getText().length());
        textDialog("Today's intention", e, s -> {
            Store.prefs(this).edit().putString(key, s.trim()).apply();
            render();
        });
    }

    private void addTask() {
        EditText e = ui.field("What needs doing?", false);
        e.setImeOptions(EditorInfo.IME_ACTION_DONE);
        textDialog("New task", e, s -> { Store.addTask(this, s); render(); });
    }

    private void editTask(JSONObject t) {
        EditText e = ui.field("Task", false);
        e.setText(t.optString("text"));
        textDialog("Edit task", e, s -> {
            if (s.trim().isEmpty()) return;
            List<JSONObject> all = Store.list(this, Store.TASKS);
            for (JSONObject o : all) {
                if (o.optLong("id") == t.optLong("id")) {
                    try { o.put("text", s.trim()); } catch (Exception ignored) {}
                }
            }
            Store.save(this, Store.TASKS, all);
            render();
        });
    }

    private void allTasks() {
        List<JSONObject> tasks = Store.tasksToday(this);
        String[] items = new String[tasks.size()];
        boolean[] checked = new boolean[tasks.size()];
        for (int i = 0; i < tasks.size(); i++) {
            items[i] = tasks.get(i).optString("text");
            checked[i] = tasks.get(i).optBoolean("done");
        }
        ui.dialog().setTitle("Today")
                .setMultiChoiceItems(items, checked, (d, w, on) -> Store.toggleTask(this, tasks.get(w).optLong("id")))
                .setPositiveButton("Done", (d, w) -> render())
                .setOnDismissListener(d -> render())
                .show();
    }

    interface Text { void got(String s); }

    void textDialog(String title, EditText e, Text done) {
        FrameLayout f = new FrameLayout(this);
        f.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0);
        f.addView(e);
        AlertDialog d = ui.dialog().setTitle(title).setView(f)
                .setPositiveButton("Save", (x, w) -> done.got(e.getText().toString()))
                .setNegativeButton("Cancel", null).create();
        e.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_DONE) {
                done.got(e.getText().toString());
                d.dismiss();
                return true;
            }
            return false;
        });
        d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
        e.requestFocus();
    }

    private void updateClock() {
        if (clock != null) clock.setText(DateFormat.getTimeFormat(this).format(new Date()));
    }

    private void showBattery(Intent i) {
        if (battery == null) return;
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        if (level < 0) return;
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
        battery.setText((level * 100 / Math.max(1, scale)) + "%" + (charging ? " charging" : " battery"));
    }

    private void updateFocusLeft() {
        if (focusLeft == null) return;
        long m = (Focus.remainingMs(this) + 59_999) / 60_000;
        if (FOCUS.equals(tab)) focusLeft.setText(String.valueOf(m));
        else focusLeft.setText(m + " min left");
    }

    // ---- read ---------------------------------------------------------------

    private View readPage() {
        LinearLayout col = ui.col();
        List<Uri> folders = Library.folders(this);
        TextView fl = ui.link(folders.isEmpty() ? "" : "Folders", v -> foldersDialog());
        col.addView(header("Read", folders.isEmpty() ? null : fl), Ui.fill());

        String reader = Apps.rolePkg(this, Apps.READER);
        if (folders.isEmpty()) {
            ui.add(col, ui.body("Choose the folder that holds your books. Margin lists every EPUB, PDF, "
                    + "MOBI, DJVU, FB2, CBZ and TXT inside it, as a quiet list you turn like pages."), 8);
            ui.add(col, ui.solid("Choose your books folder", v -> pickFolder()), 22);
            ui.add(col, ui.meta("On Boox this is usually the Books folder. Margin can only see the "
                    + "folders you choose here, nothing else."), 10);
            if (reader != null) {
                ui.add(col, ui.button("Open " + Apps.label(this, reader), v -> Apps.openRole(this, Apps.READER)), 28);
            }
            return col;
        }

        // Search and sort.
        EditText q = ui.field("Search titles", false);
        q.setText(readQuery);
        q.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        ui.add(col, q, 4);
        LinearLayout sorts = ui.row();
        String[][] s = {{"recent", "Recent"}, {"title", "A–Z"}, {"added", "Newest files"}};
        for (String[] o : s) {
            TextView c = ui.chip(o[1], o[0].equals(readSort), v -> { readSort = o[0]; render(); });
            sorts.addView(c, ui.margins(Ui.wrap(), 0, 0, 8, 0));
        }
        View sp = new View(this);
        sorts.addView(sp, Ui.weight(1));
        TextView count = ui.meta("");
        sorts.addView(count, Ui.wrap());
        ui.add(col, sorts, 12);
        ui.add(col, ui.rule(1), 12);

        Pager<JSONObject> p = new Pager<>(this, ui, 72);
        pager = p;
        p.setEmpty(scanning ? "Looking for books…" : "No books found in your folders yet.");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        col.addView(p, lp);

        Runnable fill = () -> {
            List<JSONObject> books = Library.cached(this);
            String needle = readQuery.trim().toLowerCase(Locale.ROOT);
            if (!needle.isEmpty()) {
                List<JSONObject> f = new ArrayList<>();
                for (JSONObject b : books) if (b.optString("title").toLowerCase(Locale.ROOT).contains(needle)) f.add(b);
                books = f;
            }
            Library.sort(books, readSort, this);
            count.setText(books.size() == 1 ? "1 book" : books.size() + " books");
            p.set(books, b -> bookRow(b, false));
        };
        fill.run();
        q.addTextChangedListener(new Watcher(t -> { readQuery = t; p.reset(); fill.run(); }));

        LinearLayout bottom = ui.row();
        if (reader != null) {
            bottom.addView(ui.button("Open " + Apps.label(this, reader), v -> Apps.openRole(this, Apps.READER)),
                    ui.margins(Ui.weight(1), 0, 0, 6, 0));
        }
        bottom.addView(ui.button("Look for new books", v -> scan(true)), ui.margins(Ui.weight(1), 6, 0, 0, 0));
        ui.add(col, bottom, 10);
        col.setPadding(0, 0, 0, ui.dp(12));

        long last = Store.prefs(this).getLong("libraryScanned", 0);
        if (System.currentTimeMillis() - last > 15 * 60_000L) scan(false);
        return col;
    }

    private void scan(boolean manual) {
        if (scanning) return;
        scanning = true;
        if (manual) Toast.makeText(this, "Looking for books…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            Library.scan(this);
            runOnUiThread(() -> {
                scanning = false;
                if (READ.equals(tab) && !isFinishing()) render();
            });
        }, "margin-scan").start();
    }

    private void pickFolder() {
        try {
            startActivityForResult(Library.pickFolderIntent(), REQ_FOLDER);
        } catch (Exception e) {
            Toast.makeText(this, "This device has no folder picker.", Toast.LENGTH_LONG).show();
        }
    }

    private void foldersDialog() {
        List<Uri> folders = Library.folders(this);
        String[] names = new String[folders.size()];
        for (int i = 0; i < names.length; i++) names[i] = Library.folderName(folders.get(i));
        ui.dialog().setTitle("Book folders")
                .setItems(names, (d, w) -> ui.dialog().setTitle(names[w])
                        .setMessage("Stop listing books from this folder? The files stay where they are.")
                        .setPositiveButton("Remove", (x, y) -> {
                            Library.forgetFolder(this, folders.get(w));
                            scan(false);
                            render();
                        }).setNegativeButton("Keep", null).show())
                .setPositiveButton("Add a folder", (d, w) -> pickFolder())
                .setNegativeButton("Close", null).show();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_HOME_ROLE && res != RESULT_OK && !isHome()) {
            // Some tablets skip the role dialog: fall back to the system Home setting.
            try { startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); } catch (Exception ignored) {}
            return;
        }
        if (req == REQ_FOLDER && res == RESULT_OK && data != null && data.getData() != null) {
            try {
                Library.keepFolder(this, data.getData());
                Store.prefs(this).edit().putLong("libraryScanned", 0).apply();
                tab = READ;
            } catch (SecurityException e) {
                Toast.makeText(this, "Android didn't allow that folder. Try another one.", Toast.LENGTH_LONG).show();
            }
        }
    }

    // ---- write --------------------------------------------------------------

    private View writePage() {
        LinearLayout col = ui.col();
        col.addView(header("Write", ui.link("Export", v -> Backup.exportNotes(this))), Ui.fill());
        LinearLayout acts = ui.row();
        String hw = Apps.rolePkg(this, Apps.NOTES);
        acts.addView(ui.solid(hw != null ? "Handwrite" : "Choose a pen app", v -> openNotesApp()),
                ui.margins(Ui.weight(1), 0, 0, 6, 0));
        acts.addView(ui.button("Type a note", v -> NoteActivity.newNote(this, "note")), ui.margins(Ui.weight(1), 6, 0, 6, 0));
        acts.addView(ui.button("Journal", v -> NoteActivity.journal(this)), ui.margins(Ui.weight(1), 6, 0, 0, 0));
        ui.add(col, acts, 4);
        if (hw != null) ui.add(col, ui.meta("Handwrite opens " + Apps.label(this, hw) + "."), 6);

        ui.add(col, ui.label("Typed notes and journal"), 22);
        ui.add(col, ui.rule(1), 8);
        Pager<JSONObject> p = new Pager<>(this, ui, 76);
        pager = p;
        p.setEmpty("No typed notes yet. Quotes you save from any app land here too.");
        col.addView(p, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        p.set(Store.notes(this), this::noteRow);
        col.setPadding(0, 0, 0, ui.dp(8));
        return col;
    }

    private View noteRow(JSONObject n) {
        LinearLayout r = ui.col();
        r.setPadding(0, ui.dp(10), 0, ui.dp(10));
        String title = n.optString("title");
        String body = n.optString("body").trim().replace('\n', ' ');
        if (title.isEmpty()) title = body.isEmpty() ? "Untitled" : body;
        TextView t = ui.text((n.optBoolean("pinned") ? "• " : "") + title, 19, ui.serif, ui.fg);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(t, Ui.fill());
        String kind = n.optString("kind");
        String k = "journal".equals(kind) ? "Journal" : "highlights".equals(kind) ? "Highlights" : "Note";
        TextView m = ui.meta(k + " · " + Store.ago(n.optLong("updated"))
                + (body.isEmpty() || n.optString("title").isEmpty() ? "" : " · " + body));
        m.setSingleLine(true);
        m.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(m, Ui.fill());
        ui.press(r);
        long id = n.optLong("id");
        r.setOnClickListener(v -> NoteActivity.open(this, id));
        r.setOnLongClickListener(v -> {
            boolean pinned = n.optBoolean("pinned");
            ui.dialog().setTitle(t.getText())
                    .setItems(new String[]{pinned ? "Unpin" : "Pin to top", "Delete"}, (d, w) -> {
                        if (w == 0) {
                            try { n.put("pinned", !pinned); } catch (Exception ignored) {}
                            Store.putNote(this, n);
                            render();
                        } else {
                            ui.dialog().setMessage("Delete this note? This can't be undone.")
                                    .setPositiveButton("Delete", (x, y) -> { Store.deleteNote(this, id); render(); })
                                    .setNegativeButton("Keep", null).show();
                        }
                    }).show();
            return true;
        });
        return r;
    }

    private void openNotesApp() {
        if (!Apps.openRole(this, Apps.NOTES)) {
            ui.dialog().setTitle("Which app do you write in?")
                    .setMessage("Pick your handwriting app once; Margin remembers it.")
                    .setPositiveButton("Choose", (d, w) -> pickApp("Handwriting app", p -> {
                        Apps.setRole(this, Apps.NOTES, p);
                        Apps.openPkg(this, p);
                    })).setNegativeButton("Cancel", null).show();
        }
    }

    // ---- focus --------------------------------------------------------------

    private String focusKind = "read";
    private String focusPkg = "";
    private int focusMinutes = 0;

    private View focusPage() {
        SharedPreferences sp = Store.prefs(this);
        ScrollView sv = ui.scroll();
        LinearLayout col = ui.col();
        col.setPadding(0, 0, 0, ui.dp(24));
        sv.addView(col);
        col.addView(header("Focus", null), Ui.fill());

        if (Focus.active(this)) {
            LinearLayout c = ui.col();
            c.setGravity(Gravity.CENTER_HORIZONTAL);
            c.addView(ui.label("Focusing on"), Ui.wrap());
            c.addView(ui.text(Focus.what(this), 30, ui.serif, ui.fg), Ui.wrap());
            focusLeft = ui.text("", 140, ui.serif, ui.fg);
            focusLeft.setIncludeFontPadding(false);
            c.addView(focusLeft, ui.margins(Ui.wrap(), 0, 24, 0, 0));
            updateFocusLeft();
            long end = sp.getLong("focusEnd", 0);
            c.addView(ui.meta("minutes left · ends at " + DateFormat.getTimeFormat(this).format(new Date(end))), Ui.wrap());
            ui.add(col, c, 30);
            String k = Focus.kind(this);
            String target = "read".equals(k) ? Apps.rolePkg(this, Apps.READER)
                    : "write".equals(k) ? Apps.rolePkg(this, Apps.NOTES) : Focus.pkg(this);
            if (target != null && !target.isEmpty()) {
                final String t = target;
                ui.add(col, ui.solid("Open " + Apps.label(this, t), v -> Apps.openPkg(this, t)), 36);
            }
            if ("write".equals(k)) ui.add(col, ui.button("Type in Margin", v -> NoteActivity.newNote(this, "note")), 10);
            if ("read".equals(k)) ui.add(col, ui.button("Your books", v -> go(READ)), 10);
            ui.add(col, ui.button("End session", v -> ui.dialog().setMessage("End this focus session now?")
                    .setPositiveButton("End it", (d, w) -> { Focus.finish(this, false); render(); })
                    .setNegativeButton("Keep going", null).show()), 10);
            ui.add(col, ui.meta("Apps stay one extra step away until the timer ends."), 14);
            return sv;
        }

        if (focusMinutes == 0) focusMinutes = sp.getInt("focusLastMinutes", 25);
        ui.add(col, ui.label("What will you focus on?"), 4);
        LinearLayout kinds = ui.row();
        String[][] ks = {{"read", "Reading"}, {"write", "Writing"}, {"other", focusPkg.isEmpty() ? "Other…" : Apps.label(this, focusPkg)}};
        for (String[] o : ks) {
            kinds.addView(ui.chip(o[1], o[0].equals(focusKind), v -> {
                focusKind = o[0];
                if ("other".equals(o[0])) {
                    pickApp("Focus on which app?", p -> { focusPkg = p; render(); });
                } else render();
            }), ui.margins(Ui.wrap(), 0, 0, 8, 0));
        }
        ui.add(col, kinds, 10);

        ui.add(col, ui.label("For how long?"), 26);
        LinearLayout mins = ui.row();
        for (int m : new int[]{15, 25, 45, 60, 90}) {
            mins.addView(ui.chip(m + "", m == focusMinutes, v -> { focusMinutes = m; render(); }),
                    ui.margins(Ui.wrap(), 0, 0, 8, 0));
        }
        mins.addView(ui.meta("minutes"));
        ui.add(col, mins, 10);

        ui.add(col, ui.solid("Start focus", v -> startFocus()), 30);

        boolean dnd = sp.getBoolean("focusDnd", false) && Focus.dndAllowed(this);
        TextView dn = ui.link(dnd ? "Do Not Disturb during focus: on" : "Do Not Disturb during focus: off", v -> {
            if (!Focus.dndAllowed(this)) {
                ui.dialog().setTitle("Silence notifications while you focus?")
                        .setMessage("Android asks you to allow this once. Find Margin in the list and switch it on.")
                        .setPositiveButton("Open settings", (d, w) -> {
                            sp.edit().putBoolean("focusDnd", true).apply();
                            startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
                        }).setNegativeButton("Not now", null).show();
            } else {
                sp.edit().putBoolean("focusDnd", !dnd).apply();
                render();
            }
        });
        ui.add(col, dn, 14);

        // A week of focus.
        int[] st = Focus.stats(this);
        ui.add(col, ui.label("This week"), 30);
        ui.add(col, ui.body(st[0] + (st[0] == 1 ? " session" : " sessions") + " today · " + st[1]
                + " min.  " + st[2] + " min in the last 7 days."), 6);
        ui.add(col, weekBars(Focus.week(this)), 14);
        return sv;
    }

    private View weekBars(int[] mins) {
        LinearLayout row = ui.row();
        row.setGravity(Gravity.BOTTOM);
        int max = 30;
        for (int m : mins) max = Math.max(max, m);
        long today = Store.startOfDay(System.currentTimeMillis());
        for (int i = 0; i < 7; i++) {
            LinearLayout c = ui.col();
            c.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
            TextView v = ui.meta(mins[i] > 0 ? String.valueOf(mins[i]) : "");
            c.addView(v, Ui.wrap());
            View bar = new View(this);
            bar.setBackgroundColor(i == 6 ? ui.accent : ui.fg);
            int h = Math.max(ui.dp(2), (int) (ui.dp(90) * (mins[i] / (float) max)));
            c.addView(bar, new LinearLayout.LayoutParams(ui.dp(22), h));
            long day = today - (6 - i) * 86_400_000L;
            c.addView(ui.meta(DateFormat.format("EEE", day).toString().substring(0, 1)), Ui.wrap());
            row.addView(c, new LinearLayout.LayoutParams(0, ui.dp(130), 1f));
        }
        return row;
    }

    private void startFocus() {
        String pkg = "other".equals(focusKind) ? focusPkg : "";
        Store.prefs(this).edit().putInt("focusLastMinutes", focusMinutes).apply();
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !Store.prefs(this).getBoolean("askedNotif", false)) {
            Store.prefs(this).edit().putBoolean("askedNotif", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 3);
        }
        Focus.start(this, focusMinutes, focusKind, pkg);
        String target = "read".equals(focusKind) ? Apps.rolePkg(this, Apps.READER)
                : "write".equals(focusKind) ? Apps.rolePkg(this, Apps.NOTES) : pkg;
        render();
        if (target != null && !target.isEmpty()) Apps.openPkg(this, target);
    }

    private void gateApps() {
        long m = (Focus.remainingMs(this) + 59_999) / 60_000;
        ui.dialog().setTitle("You're focusing on " + Focus.what(this))
                .setMessage(m + " minutes to go. Open the app list anyway?")
                .setPositiveButton("Keep focusing", null)
                .setNeutralButton("Open apps", (d, w) -> { tab = APPS; build(); })
                .show();
    }

    // ---- ask ----------------------------------------------------------------

    private View askPage() {
        LinearLayout col = ui.col();
        TextView who = ui.link(Ai.ready(this) ? Ai.name(Ai.provider(this)) : "Set up", v -> SettingsActivity.open(this, "ai"));
        col.addView(header("Ask", who), Ui.fill());

        if (!Ai.ready(this)) {
            ui.add(col, ui.body("Margin's AI plans your day, tidies your notes, explains what you're "
                    + "reading and helps you reflect. It uses your own account with the provider you choose."), 8);
            ui.add(col, ui.solid("Set up AI", v -> SettingsActivity.open(this, "ai")), 22);
            ui.add(col, ui.meta("Claude, OpenAI, Gemini, OpenRouter, or a model on your own computer. Your key "
                    + "is encrypted on this tablet and only ever sent to that provider."), 12);
            ui.add(col, ui.meta("Tip: select text in any app and choose “Ask Margin” to explain, summarise "
                    + "or save it."), 18);
            return col;
        }

        if (chat.isEmpty()) {
            ui.add(col, ui.label("Start with"), 6);
            LinearLayout r1 = ui.row(), r2 = ui.row();
            r1.addView(ui.button("Plan my day", v -> quick("plan")), ui.margins(Ui.weight(1), 0, 0, 6, 0));
            r1.addView(ui.button("Tidy my notes", v -> quick("notes")), ui.margins(Ui.weight(1), 6, 0, 0, 0));
            r2.addView(ui.button("Reflect on today", v -> quick("reflect")), ui.margins(Ui.weight(1), 0, 0, 6, 0));
            r2.addView(ui.button("Weekly review", v -> quick("week")), ui.margins(Ui.weight(1), 6, 0, 0, 0));
            ui.add(col, r1, 10);
            ui.add(col, r2, 10);
            ui.add(col, ui.meta("Each one sends only what it needs (for example your tasks and intention) to "
                    + Ai.name(Ai.provider(this)) + "."), 10);
        }

        // Conversation, turned in page-sized steps.
        final ScrollView sv = ui.scroll();
        LinearLayout talk = ui.col();
        sv.addView(talk);
        for (String[] m : chat) {
            boolean me = "user".equals(m[0]);
            ui.add(talk, ui.label(me ? "You" : "Margin"), 14);
            String shown = me && m.length > 2 ? m[2] : m[1];
            TextView t = ui.body(shown);
            t.setTextIsSelectable(true);
            if (me) t.setTextColor(ui.muted);
            ui.add(talk, t, 4);
        }
        if (!chat.isEmpty()) {
            String last = chat.get(chat.size() - 1)[1];
            LinearLayout acts = ui.row();
            acts.addView(ui.link("Save to notes", v -> {
                JSONObject n = Store.newNote("note", "From Ask · " + Store.shortDate(System.currentTimeMillis()), last);
                Store.putNote(this, n);
                Toast.makeText(this, "Saved in Write", Toast.LENGTH_SHORT).show();
            }), Ui.wrap());
            List<String> b = Ai.bullets(last);
            if (!b.isEmpty()) {
                acts.addView(ui.link("Add " + b.size() + " as tasks", v -> {
                    for (String s : b) Store.addTask(this, s);
                    Toast.makeText(this, "Added to Today", Toast.LENGTH_SHORT).show();
                }), ui.margins(Ui.wrap(), 16, 0, 0, 0));
            }
            acts.addView(new View(this), Ui.weight(1));
            acts.addView(ui.link("New chat", v -> { chat.clear(); render(); }), Ui.wrap());
            ui.add(talk, acts, 10);
        }
        col.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        if (!chat.isEmpty()) {
            LinearLayout turn = ui.row();
            turn.setGravity(Gravity.CENTER);
            TextView up = ui.link("‹ Up", v -> sv.scrollBy(0, -(int) (sv.getHeight() * 0.9f)));
            TextView down = ui.link("Down ›", v -> sv.scrollBy(0, (int) (sv.getHeight() * 0.9f)));
            turn.addView(up, ui.margins(Ui.wrap(), 0, 0, 30, 0));
            turn.addView(down, Ui.wrap());
            col.addView(turn, Ui.fill());
            sv.post(() -> sv.scrollTo(0, Math.max(0, talk.getHeight() - sv.getHeight())));
        }

        LinearLayout in = ui.row();
        EditText e = ui.field(chat.isEmpty() ? "Ask anything" : "Ask a follow-up", true);
        e.setMinLines(1);
        e.setMaxLines(5);
        e.setText(draft);
        e.addTextChangedListener(new Watcher(t -> draft = t));
        in.addView(e, Ui.weight(1));
        in.addView(ui.solid("Send", v -> {
            String q = e.getText().toString().trim();
            if (q.isEmpty()) return;
            draft = "";
            send(q, q);
        }), ui.margins(Ui.wrap(), 10, 0, 0, 0));
        ui.add(col, in, 8);
        col.setPadding(0, 0, 0, ui.dp(12));
        return col;
    }

    /** Sends a question; "shown" is what appears in the conversation, "full" what the model sees. */
    private void send(String full, String shown) {
        chat.add(new String[]{"user", full, shown});
        List<String[]> msgs = new ArrayList<>();
        for (String[] m : chat) msgs.add(new String[]{m[0], m[1]});
        AiRun.ask(this, ui, msgs, answer -> {
            chat.add(new String[]{"assistant", answer});
            render();
        });
        render();
    }

    private void quick(String which) {
        long now = System.currentTimeMillis();
        SharedPreferences p = Store.prefs(this);
        StringBuilder ctx = new StringBuilder();
        String intention = p.getString("intention_" + Store.dayKey(now), "");
        String time = DateFormat.getTimeFormat(this).format(new Date(now));
        switch (which) {
            case "plan": {
                ctx.append("It is ").append(time).append(" on ").append(Store.longDate(now)).append(".\n");
                if (!intention.isEmpty()) ctx.append("My intention for today: ").append(intention).append("\n");
                ctx.append("My open tasks:\n");
                for (JSONObject t : Store.tasksToday(this)) if (!t.optBoolean("done")) ctx.append("- ").append(t.optString("text")).append("\n");
                List<JSONObject> rec = Store.list(this, Store.RECENT);
                if (!rec.isEmpty()) {
                    ctx.append("Books I'm reading: ");
                    for (int i = 0; i < Math.min(3, rec.size()); i++) ctx.append(i > 0 ? "; " : "").append(rec.get(i).optString("title"));
                    ctx.append("\n");
                }
                ctx.append("Daily goals: read ").append(p.getInt("goalRead", 30)).append(" min, write ")
                        .append(p.getInt("goalWrite", 15)).append(" min.\n\n");
                ctx.append("Help me plan the rest of today. Put my tasks in a sensible order, say which to drop or "
                        + "move if there are too many, and include one or two focus blocks for reading or writing. "
                        + "Keep it short. End with the tasks for today as '- ' lines (at most 7), nothing after them.");
                send(ctx.toString(), "Plan my day");
                return;
            }
            case "notes": {
                List<JSONObject> notes = Store.notes(this);
                if (notes.isEmpty()) {
                    Toast.makeText(this, "No typed notes yet", Toast.LENGTH_SHORT).show();
                    return;
                }
                int n = Math.min(10, notes.size());
                ctx.append("Here are my ").append(n).append(" most recent notes.\n\n");
                for (int i = 0; i < n; i++) {
                    JSONObject o = notes.get(i);
                    String body = o.optString("body");
                    if (body.length() > 1200) body = body.substring(0, 1200) + "…";
                    ctx.append("Note ").append(i + 1).append(": ").append(o.optString("title")).append("\n").append(body).append("\n\n");
                }
                ctx.append("Group them into a few themes, point out loose ends and ideas worth developing, and list "
                        + "concrete next actions as '- ' lines at the end.");
                final String q = ctx.toString();
                ui.dialog().setTitle("Send notes?")
                        .setMessage("This sends your " + n + " latest typed notes to " + Ai.name(Ai.provider(this)) + ".")
                        .setPositiveButton("Send", (d, w) -> send(q, "Tidy my notes"))
                        .setNegativeButton("Cancel", null).show();
                return;
            }
            case "reflect": {
                int[] u = Usage.allowed(this) ? Usage.today(this) : null;
                int[] f = Focus.stats(this);
                ctx.append("Today is ").append(Store.longDate(now)).append(".\n");
                if (!intention.isEmpty()) ctx.append("My intention was: ").append(intention).append("\n");
                ctx.append("Done today:\n");
                for (JSONObject t : Store.tasksToday(this)) if (t.optBoolean("done")) ctx.append("- ").append(t.optString("text")).append("\n");
                ctx.append("Still open:\n");
                for (JSONObject t : Store.tasksToday(this)) if (!t.optBoolean("done")) ctx.append("- ").append(t.optString("text")).append("\n");
                if (u != null) ctx.append("Minutes reading: ").append(u[0]).append(", writing: ").append(u[1]).append("\n");
                ctx.append("Focus sessions: ").append(f[0]).append(" (").append(f[1]).append(" min)\n");
                JSONObject j = Store.journalToday(this);
                if (!j.optString("body").trim().isEmpty()) ctx.append("My journal so far:\n").append(j.optString("body")).append("\n");
                ctx.append("\nWrite a short, kind and honest reflection on my day (4 sentences at most), then give me "
                        + "three questions to answer in my journal tonight.");
                send(ctx.toString(), "Reflect on today");
                return;
            }
            default: {
                long weekAgo = Store.startOfDay(now) - 6 * 86_400_000L;
                int[] wk = Focus.week(this);
                ctx.append("This is my week up to ").append(Store.longDate(now)).append(".\n");
                ctx.append("Focus minutes per day, oldest first: ");
                for (int i = 0; i < 7; i++) ctx.append(i > 0 ? ", " : "").append(wk[i]);
                ctx.append("\nTasks finished:\n");
                for (JSONObject t : Store.list(this, Store.TASKS)) if (t.optBoolean("done") && t.optLong("doneAt") >= weekAgo) ctx.append("- ").append(t.optString("text")).append("\n");
                ctx.append("Still open:\n");
                for (JSONObject t : Store.list(this, Store.TASKS)) if (!t.optBoolean("done")) ctx.append("- ").append(t.optString("text")).append("\n");
                ctx.append("Books opened: ");
                for (JSONObject r : Store.list(this, Store.RECENT)) if (r.optLong("ts") >= weekAgo) ctx.append(r.optString("title")).append("; ");
                ctx.append("\nNotes written: ");
                for (JSONObject o : Store.notes(this)) if (o.optLong("updated") >= weekAgo) ctx.append(o.optString("title")).append("; ");
                ctx.append("\n\nGive me a brief weekly review: what went well, what slipped, one pattern you notice, "
                        + "and three priorities for next week as '- ' lines at the end.");
                send(ctx.toString(), "Weekly review");
            }
        }
    }

    // ---- apps ---------------------------------------------------------------

    private List<Apps.App> appCache;

    private void refreshApps() {
        appCache = null;
        if ((APPS.equals(tab) || HOME.equals(tab)) && content != null && !isFinishing()) render();
    }

    private View appsPage() {
        LinearLayout col = ui.col();
        if (appCache == null) appCache = Apps.load(this);
        TextView count = ui.meta(appCache.size() + " apps");
        col.addView(header("Apps", count), Ui.fill());
        EditText q = ui.field("Find an app", false);
        q.setText(appQuery);
        ui.add(col, q, 0);
        ui.add(col, ui.rule(1), 12);
        Pager<Apps.App> p = new Pager<>(this, ui, 60);
        pager = p;
        col.addView(p, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        Runnable fill = () -> {
            String needle = appQuery.trim().toLowerCase(Locale.ROOT);
            List<Apps.App> list = new ArrayList<>();
            for (Apps.App a : appCache) if (needle.isEmpty() || a.label.toLowerCase(Locale.ROOT).contains(needle)) list.add(a);
            p.set(list, this::appRow);
        };
        fill.run();
        q.addTextChangedListener(new Watcher(t -> { appQuery = t; p.reset(); fill.run(); }));
        q.setOnEditorActionListener((v, id, ev) -> {
            String needle = appQuery.trim().toLowerCase(Locale.ROOT);
            for (Apps.App a : appCache) {
                if (!needle.isEmpty() && a.label.toLowerCase(Locale.ROOT).contains(needle)) { Apps.open(this, a); return true; }
            }
            return false;
        });

        LinearLayout bottom = ui.row();
        int hidden = Apps.hidden(this).size();
        bottom.addView(ui.link("Margin settings", v -> SettingsActivity.open(this, null)), Ui.wrap());
        bottom.addView(new View(this), Ui.weight(1));
        if (hidden > 0) bottom.addView(ui.link("Hidden (" + hidden + ")", v -> hiddenDialog()), ui.margins(Ui.wrap(), 0, 0, 16, 0));
        bottom.addView(ui.link("Android settings", v -> {
            startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }), Ui.wrap());
        ui.add(col, bottom, 4);
        col.setPadding(0, 0, 0, ui.dp(6));
        return col;
    }

    private View appRow(Apps.App a) {
        LinearLayout r = ui.row();
        TextView t = ui.text(a.label, 19, ui.serif, ui.fg);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(t, Ui.weight(1));
        String k = Apps.kind(this, a.pkg);
        boolean pinned = Apps.pinned(this).contains(a.pkg);
        String tag = ("read".equals(k) ? "reading" : "write".equals(k) ? "writing" : "") + (pinned ? (k.isEmpty() ? "" : " · ") + "shelf" : "");
        if (!tag.isEmpty()) r.addView(ui.meta(tag), Ui.wrap());
        ui.press(r);
        r.setOnClickListener(v -> Apps.open(this, a));
        r.setOnLongClickListener(v -> { appMenu(a); return true; });
        return r;
    }

    private void appMenu(Apps.App a) {
        boolean pinned = Apps.pinned(this).contains(a.pkg);
        String k = Apps.kind(this, a.pkg);
        String[] items = {
                pinned ? "Remove from shelf" : "Add to home shelf",
                "read".equals(k) ? "✓ Counts as reading" : "Counts as reading",
                "write".equals(k) ? "✓ Counts as writing" : "Counts as writing",
                k.isEmpty() ? "✓ Doesn't count" : "Doesn't count",
                "Hide from this list",
                "App info"};
        ui.dialog().setTitle(a.label).setItems(items, (d, w) -> {
            switch (w) {
                case 0:
                    if (!pinned && Apps.pinned(this).size() >= 8) {
                        Toast.makeText(this, "The shelf holds 8 apps", Toast.LENGTH_SHORT).show();
                    } else Apps.togglePin(this, a.pkg);
                    break;
                case 1: Apps.setKind(this, a.pkg, "read"); break;
                case 2: Apps.setKind(this, a.pkg, "write"); break;
                case 3: Apps.setKind(this, a.pkg, ""); break;
                case 4: Apps.setHidden(this, a.pkg, true); appCache = null; break;
                default: Apps.appInfo(this, a.pkg);
            }
            render();
        }).show();
    }

    private void hiddenDialog() {
        List<String> h = new ArrayList<>(Apps.hidden(this));
        String[] names = new String[h.size()];
        for (int i = 0; i < names.length; i++) names[i] = Apps.label(this, h.get(i));
        ui.dialog().setTitle("Tap to show again").setItems(names, (d, w) -> {
            Apps.setHidden(this, h.get(w), false);
            appCache = null;
            render();
        }).setNegativeButton("Close", null).show();
    }

    interface Picked { void pkg(String p); }

    void pickApp(String title, Picked done) {
        List<Apps.App> all = Apps.load(this);
        String[] names = new String[all.size()];
        for (int i = 0; i < names.length; i++) names[i] = all.get(i).label;
        ui.dialog().setTitle(title).setItems(names, (d, w) -> done.pkg(all.get(w).pkg))
                .setNegativeButton("Cancel", null).show();
    }

    void openApp(String pkg) {
        if (!Apps.openPkg(this, pkg)) Toast.makeText(this, "Couldn't open that app", Toast.LENGTH_SHORT).show();
    }

    // ---- home role ----------------------------------------------------------

    boolean isHome() {
        RoleManager rm = getSystemService(RoleManager.class);
        return rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME) && rm.isRoleHeld(RoleManager.ROLE_HOME);
    }

    void askForHome() {
        RoleManager rm = getSystemService(RoleManager.class);
        try {
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_HOME_ROLE);
                return;
            }
        } catch (Exception ignored) {}
        try {
            startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    /** Small TextWatcher that only reports the new text. */
    static final class Watcher implements TextWatcher {
        private final Text t;
        Watcher(Text t) { this.t = t; }
        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
        @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
        @Override public void afterTextChanged(Editable e) { t.got(e.toString()); }
    }
}
