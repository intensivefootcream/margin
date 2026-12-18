package app.margin;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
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
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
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
 * Home (today), Library (your books), Notes (Boox Notes, typed notes, journal),
 * Focus (one thing at a time), Ask (AI with your own key) and Apps.
 */
public class MainActivity extends Activity {
    static final String HOME = "home", READ = "read", WRITE = "write", FOCUS = "focus", ASK = "ask", APPS = "apps";
    private static final String[] TABS = {HOME, READ, WRITE, FOCUS, ASK, APPS};
    private static final String[] TAB_NAMES = {"Home", "Library", "Notes", "Focus", "Ask", "Apps"};
    private static final int[] TAB_ICONS = {R.drawable.ic_nav_home, R.drawable.ic_nav_read, R.drawable.ic_nav_write,
            R.drawable.ic_nav_focus, R.drawable.ic_nav_ask, R.drawable.ic_nav_apps};
    private static final int REQ_FOLDER = 10, REQ_HOME_ROLE = 11;

    private Ui ui;
    private String tab = HOME;
    private FrameLayout content;
    private Pager<?> pager;
    private TextView clock, battery, focusLeft;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Gestures.Watcher gestures;
    /** How much Today leaves out to fit one screen (0 = everything). */
    private int homeFit = 0;
    private TextView railTime, railStat;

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
        Updater.schedule(this);
        if (b != null) tab = b.getString("tab", HOME);
        gestures = new Gestures.Watcher(this, this::gesture);
        getSystemService(LauncherApps.class).registerCallback(appsChanged, main);
        if (Build.VERSION.SDK_INT >= 33) {
            // Back goes to the Home page; on Home it does nothing (this is the home screen).
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, () -> {
                        if (!HOME.equals(tab)) go(HOME);
                    });
        }
        handleExtras(getIntent());
        // First time: a short tour of what's where.
        if (b == null && TourActivity.due(this)) TourActivity.open(this);
    }

    /** "tab" opens a page directly (used by tests and shortcuts); "demo" fills sample data in debug builds. */
    private void handleExtras(Intent i) {
        if (i == null) return;
        if (BuildConfig.DEBUG && i.getBooleanExtra("demo", false)) Demo.fill(this);
        if (BuildConfig.DEBUG && i.getStringExtra("theme") != null) {
            Store.prefs(this).edit().putString("theme", i.getStringExtra("theme")).apply();
            i.removeExtra("theme");
        }
        if (BuildConfig.DEBUG && i.hasExtra("hideTop")) {
            Store.prefs(this).edit().putBoolean("hideTopBar", i.getBooleanExtra("hideTop", true)).apply();
            i.removeExtra("hideTop");
            Ui.tuckNavigation(this);
        }
        if (BuildConfig.DEBUG && i.hasExtra("hideNav")) {
            Store.prefs(this).edit().putBoolean("hideNavBar", i.getBooleanExtra("hideNav", false)).apply();
            i.removeExtra("hideNav");
            Ui.tuckNavigation(this);
        }
        if (BuildConfig.DEBUG && i.hasExtra("penJournal")) {
            Store.prefs(this).edit().putBoolean("journalPen", i.getBooleanExtra("penJournal", true)).apply();
            i.removeExtra("penJournal");
        }
        String t = i.getStringExtra("tab");
        if (t != null) for (String x : TABS) if (x.equals(t)) tab = t;
        String open = i.getStringExtra("open");
        if ("settings".equals(open)) SettingsActivity.open(this, i.getStringExtra("section"));
        else if ("journal".equals(open)) NoteActivity.journal(this);
        else if ("tour".equals(open)) TourActivity.open(this, i.getIntExtra("page", 0));
        else if ("handpad".equals(open) && BuildConfig.DEBUG) {
            handDialog("New task", "What needs doing?", "", Demo.INK_PAD, (text, ink) -> { Store.addTask(this, text, ink); render(); });
        }
        i.removeExtra("tab");
        i.removeExtra("open");
        i.removeExtra("demo");
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("tab", tab);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Ui.tuckNavigation(this);
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        f.addAction(Intent.ACTION_DATE_CHANGED);
        f.addAction(Intent.ACTION_BATTERY_CHANGED);
        registerReceiver(tick, f);
        try { getSystemService(android.net.ConnectivityManager.class).registerDefaultNetworkCallback(netWatch); } catch (Exception ignored) {}
        build();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(tick); } catch (IllegalArgumentException ignored) {}
        try { getSystemService(android.net.ConnectivityManager.class).unregisterNetworkCallback(netWatch); } catch (Exception ignored) {}
    }

    @Override
    protected void onDestroy() {
        getSystemService(LauncherApps.class).unregisterCallback(appsChanged);
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        boolean explicit = intent.hasExtra("tab");
        // Pressing Home while already on Margin returns to the Home page.
        if (!explicit && Intent.ACTION_MAIN.equals(intent.getAction())) tab = HOME;
        handleExtras(intent);
        if (content != null) build();
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (content != null) build();
    }

    @Override
    public void onBackPressed() {
        if (!HOME.equals(tab)) go(HOME);
        // On Home, Back does nothing: this is the home screen.
    }

    // ---- gestures -------------------------------------------------------------

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (palm.drop(e)) return true;
        if (gestures != null) gestures.touch(e);
        return super.dispatchTouchEvent(e);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        Palm.saw(e);
        if (gestures != null) gestures.hover(e);
        return super.dispatchGenericMotionEvent(e);
    }

    private void gesture(String g) {
        String a = Gestures.action(this, g);
        if ("none".equals(a)) return;
        if (Gestures.needsHelper(a)) {
            if (!Gestures.system(this, a)) lockMissing(g);
            return;
        }
        if ("notifications".equals(a) || "quick".equals(a)) {
            if (!Gestures.system(this, a))
                Toast.makeText(this, "This tablet doesn't let apps open that panel. Swipe down from the top edge instead.", Toast.LENGTH_LONG).show();
            return;
        }
        if (a.startsWith("app:")) {
            if (!Apps.openPkg(this, a.substring(4))) Toast.makeText(this, "That app isn't installed any more", Toast.LENGTH_SHORT).show();
            return;
        }
        switch (a) {
            case "clean": Ui.cleanScreen(this); break;
            case "handwrite": NoteActivity.journal(this); break;
            case "notebook": openRole(Apps.NOTES); break;
            case "task": addTask(); break;
            case "note": NoteActivity.newNote(this, "note"); break;
            case "settings": SettingsActivity.open(this, null); break;
            default:
                for (String t : TABS) if (t.equals(a) && !t.equals(tab)) go(t);
        }
    }

    /** A gesture wants to lock the tablet, but Margin may not lock yet. */
    private void lockMissing(String g) {
        ui.dialog().setTitle("Let Margin lock the screen")
                .setMessage("Android asks once before an app may lock the screen. Margin can do nothing else with it.\n\n"
                        + "Good to know: after this kind of lock, Android asks for your PIN once (no fingerprint or face).")
                .setPositiveButton("Allow", (d, w) -> Gestures.openHelperSettings(this))
                .setNegativeButton("Turn this gesture off", (d, w) -> Gestures.set(this, g, "none"))
                .show();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (gestures != null && gestures.key(e)) return true;
        if (e.getAction() == KeyEvent.ACTION_DOWN && pager != null) {
            int k = e.getKeyCode();
            if (k == KeyEvent.KEYCODE_PAGE_DOWN) {
                if (pager.turn(1)) return true;
            } else if (k == KeyEvent.KEYCODE_PAGE_UP) {
                if (pager.turn(-1)) return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    // ---- frame --------------------------------------------------------------

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) Ui.tuckNavigation(this);
    }

    private void build() {
        ui = new Ui(this);
        ui.apply(this);
        Ui.tuckNavigation(this);
        content = new FrameLayout(this);
        if (sideNav()) {
            // Tabs in a slim bar on the left; Android's own bar keeps the bottom.
            LinearLayout root = ui.row();
            root.setGravity(Gravity.TOP);
            root.setFitsSystemWindows(true);
            root.addView(rail(), new LinearLayout.LayoutParams(ui.dp(70), ViewGroup.LayoutParams.MATCH_PARENT));
            View edge = new View(this);
            edge.setBackgroundColor(ui.clay ? ui.line : ui.fg);
            root.addView(edge, new LinearLayout.LayoutParams(Math.max(1, ui.dp(ui.mono ? 1.5f : 1)), ViewGroup.LayoutParams.MATCH_PARENT));
            root.addView(content, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            setContentView(root);
        } else {
            LinearLayout root = ui.col();
            root.setFitsSystemWindows(true);
            root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            root.addView(ui.rule(1));
            root.addView(nav(), Ui.fill());
            setContentView(root);
        }
        homeFit = 0;
        render();
    }

    /** Tabs on the left (the default) or along the bottom. */
    boolean sideNav() { return Store.prefs(this).getBoolean("navSide", true); }

    /** The side bar: the six pages from the top, Settings at the foot. */
    private View rail() {
        LinearLayout bar = ui.col();
        bar.setPadding(0, ui.dp(18), 0, ui.dp(14));
        for (int i = 0; i < TABS.length; i++) {
            final String t = TABS[i];
            bar.addView(railCell(TAB_ICONS[i], TAB_NAMES[i], t.equals(tab), v -> go(t)), Ui.fill());
        }
        View fill = new View(this);
        bar.addView(fill, new LinearLayout.LayoutParams(1, 0, 1f));
        railTime = railStat = null;
        if (!HOME.equals(tab)) {
            // Android's top bar is hidden, so the time, Wi-Fi and battery live here on every other page.
            railTime = ui.text("", 15, ui.serif, ui.fg);
            railTime.setGravity(Gravity.CENTER);
            railStat = ui.text("", 11.5f, ui.sans, ui.muted);
            railStat.setGravity(Gravity.CENTER);
            railStat.setLineSpacing(0, 1.15f);
            bar.addView(railTime, Ui.fill());
            bar.addView(railStat, ui.margins(Ui.fill(), 0, 2, 0, 10));
        }
        bar.addView(railCell(R.drawable.ic_gear, "Settings", false, v -> SettingsActivity.open(this, null)), Ui.fill());
        return bar;
    }

    private View railCell(int icon, String name, boolean on, View.OnClickListener l) {
        LinearLayout cell = ui.row();
        cell.setGravity(Gravity.CENTER_VERTICAL);
        View mark = new View(this);
        mark.setBackground(on ? ui.box(0, 0, ui.accent, 2) : null);
        cell.addView(mark, new LinearLayout.LayoutParams(ui.dp(3), ui.dp(34)));
        LinearLayout c = ui.col();
        c.setGravity(Gravity.CENTER);
        c.addView(ui.icon(icon, 24, on ? ui.fg : ui.muted));
        // Labels as large as the slim bar allows, so they read easily on e-ink.
        TextView t = ui.text(name, 13.5f, on ? ui.sansBold : ui.sans, on ? ui.fg : ui.muted);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        c.addView(t, ui.margins(Ui.wrap(), 0, 4, 0, 0));
        cell.addView(c, ui.margins(Ui.weight(1), 0, 0, 3, 0));
        cell.setMinimumHeight(ui.dp(76));
        cell.setPadding(0, ui.dp(6), 0, ui.dp(6));
        cell.setContentDescription(name);
        ui.press(cell);
        cell.setOnClickListener(l);
        return cell;
    }

    private View nav() {
        LinearLayout bar = ui.row();
        bar.setPadding(ui.dp(8), 0, ui.dp(8), 0);
        for (int i = 0; i < TABS.length; i++) {
            final String t = TABS[i];
            boolean on = t.equals(tab);
            LinearLayout cell = ui.col();
            cell.setGravity(Gravity.CENTER);
            ImageView ic = ui.icon(TAB_ICONS[i], 24, on ? ui.fg : ui.muted);
            cell.addView(ic);
            TextView l = ui.text(TAB_NAMES[i], 12.5f, on ? ui.sansBold : ui.sans, on ? ui.fg : ui.muted);
            l.setGravity(Gravity.CENTER);
            cell.addView(l, ui.margins(Ui.wrap(), 0, 3, 0, 0));
            View mark = new View(this);
            mark.setBackgroundColor(on ? ui.accent : 0);
            cell.addView(mark, ui.margins(new LinearLayout.LayoutParams(ui.dp(20), ui.dp(2.5f)), 0, 4, 0, 0));
            cell.setPadding(0, ui.dp(10), 0, ui.dp(6));
            cell.setMinimumHeight(ui.dp(68));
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
        content.addView(ui.page(v, 720));
        updateClock();
        Intent bat = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (bat != null) showBattery(bat);
    }

    /** Width of the page column in dp, for grids. */
    private int columnDp() {
        int w = getResources().getConfiguration().screenWidthDp;
        return Math.min(720, Math.max(280, w - 48));
    }

    /** Title row shared by every page; tapping it cleans e-ink ghosting. */
    private LinearLayout header(String title, View right) {
        LinearLayout h = ui.row();
        h.setPadding(0, ui.dp(28), 0, ui.dp(14));
        TextView t = ui.title(title);
        h.addView(t, Ui.weight(1));
        if (right != null) h.addView(right, Ui.wrap());
        return h;
    }

    private TextView muted(String s) {
        TextView t = ui.body(s);
        t.setTextColor(ui.muted);
        return t;
    }

    // ---- home ---------------------------------------------------------------

    private View homePage() {
        LinearLayout outer = ui.col();
        ScrollView sv = ui.scroll();
        LinearLayout col = ui.col();
        col.setPadding(0, 0, 0, ui.dp(16));
        sv.addView(col);
        outer.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        long now = System.currentTimeMillis();

        // Date and time, like the top of a diary page.
        LinearLayout head = ui.row();
        head.setGravity(Gravity.BOTTOM);
        head.setPadding(0, ui.dp(2), 0, ui.dp(14));
        LinearLayout left = ui.col();
        LinearLayout greet = ui.row();
        greet.setGravity(Gravity.CENTER_VERTICAL);
        int hour = Integer.parseInt(DateFormat.format("H", now).toString());
        int doodle = hour >= 5 && hour < 12 ? R.drawable.ic_sun : hour < 18 && hour >= 12 ? R.drawable.ic_cup : R.drawable.ic_moon;
        String hello = hour < 5 ? "Good night" : hour < 12 ? "Good morning" : hour < 18 ? "Good afternoon" : "Good evening";
        greet.addView(ui.icon(doodle, 18, ui.accent));
        String who = Store.prefs(this).getString("userName", "").trim();
        greet.addView(ui.label("  " + DateFormat.format("EEEE", now) + " · " + hello + (who.isEmpty() ? "" : ", " + who)), Ui.weight(1));
        // Settings: a quiet gear on the greeting line, no frame (a big touch area all the same).
        FrameLayout gear = new FrameLayout(this);
        gear.addView(ui.icon(R.drawable.ic_gear, 20, ui.muted), new FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER));
        gear.setContentDescription("Margin settings");
        ui.press(gear, null);
        gear.setOnClickListener(v -> SettingsActivity.open(this, null));
        // Wi-Fi and battery on the greeting line, so the head of the page stays short.
        battery = ui.meta("");
        battery.setGravity(Gravity.END);
        greet.addView(battery, Ui.wrap());
        if (!sideNav()) greet.addView(gear, ui.margins(new LinearLayout.LayoutParams(ui.dp(44), ui.dp(36)), 0, 0, -10, 0));
        greet.setPadding(0, ui.dp(20), 0, 0);
        col.addView(greet, Ui.fill());
        TextView date = ui.title(DateFormat.format("d MMMM", now));
        date.setTextSize(44 * ui.scale);
        left.addView(date, Ui.wrap());
        head.addView(left, Ui.weight(1));
        LinearLayout right = ui.col();
        right.setGravity(Gravity.END);
        clock = ui.text("", 28, ui.serif, ui.fg);
        clock.setGravity(Gravity.END);
        right.addView(clock, Ui.wrap());
        head.addView(right, Ui.wrap());
        col.addView(head, Ui.fill());
        col.addView(ui.rule(2));
        updateClock();

        // A few sentences about the day, written by your AI from what Margin knows.
        if (Brief.on(this)) {
            String cached = Brief.cached(this);
            TextView brief = ui.text(cached != null ? cached : "Writing a few lines about your day…", 17,
                    ui.serif, cached != null ? ui.fg : ui.muted);
            brief.setLineSpacing(0, 1.3f);
            if (homeFit >= 5) {
                brief.setMaxLines(3);
                brief.setEllipsize(TextUtils.TruncateAt.END);
            }
            brief.setPadding(0, ui.dp(14), 0, ui.dp(4));
            ui.press(brief);
            Brief.Done show = text -> runOnUiThread(() -> {
                brief.setText(text);
                brief.setTextColor(ui.fg);
            });
            brief.setOnClickListener(v -> {
                brief.setTextColor(ui.muted);
                Brief.refresh(this, true, show);
            });
            brief.setOnLongClickListener(v -> {
                ui.dialog().setTitle("Day summary")
                        .setMessage("Written by your AI from your intention, calendar, tasks, reading and focus. "
                                + "Tap it to write it again. Turn it off here or in Settings → Home screen.")
                        .setPositiveButton("Turn off", (d, w) -> {
                            Store.prefs(this).edit().putBoolean("dayBrief", false).apply();
                            render();
                        }).setNegativeButton("Keep", null).show();
                return true;
            });
            col.addView(brief, Ui.fill());
            Brief.refresh(this, false, show);
        }
        Intent bat = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (bat != null) showBattery(bat);

        if (!isHome()) ui.add(col, ui.link("Make Margin your home screen", v -> askForHome()), 8);

        // One line for the day, typed or in your own hand.
        String skipKey = "intentionSkip_" + Store.dayKey(now);
        boolean skipped = Store.prefs(this).getBoolean(skipKey, false);
        String key = "intention_" + Store.dayKey(now);
        if (!skipped) ui.add(col, section("Intention", Store.prefs(this).getString(key, "").isEmpty()
                && !Ink.has(Store.prefs(this).getString("intentionInk_" + Store.dayKey(now), "")) ? "Skip today" : null, v -> {
            Store.prefs(this).edit().putBoolean(skipKey, true).apply();
            render();
        }), 26);
        String intent = Store.prefs(this).getString(key, "");
        String intentInk = Store.prefs(this).getString("intentionInk_" + Store.dayKey(now), "");
        if (skipped) {
            // Skipped for today: nothing here until tomorrow.
        } else if (Ink.has(intentInk)) {
            Ink.Show is = new Ink.Show(this, ui);
            is.set(intentInk, ui.fg, false);
            ui.press(is);
            is.setOnClickListener(v -> editIntention());
            ui.add(col, inkHeight(is, 58), 4);
        } else {
            TextView it = ui.text(intent.isEmpty() ? "What matters most today?" : intent,
                    intent.isEmpty() ? 20 : 23, ui.serifItalic, intent.isEmpty() ? ui.muted : ui.fg);
            it.setLineSpacing(0, 1.2f);
            it.setPadding(0, ui.dp(10), 0, ui.dp(10));
            ui.press(it);
            it.setOnClickListener(v -> editIntention());
            ui.add(col, it, 2);
        }

        // Focus in progress.
        if (Focus.active(this)) {
            LinearLayout f = ui.row();
            f.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
            ui.press(f, ui.box(ui.accent, 1.5f, ui.bg, 8));
            f.addView(ui.icon(R.drawable.ic_nav_focus, 22, ui.accent));
            TextView ft = ui.text("  Focusing on " + Focus.what(this), 17, ui.sansBold, ui.fg);
            focusLeft = ui.text("", 17, ui.serif, ui.accent);
            f.addView(ft, Ui.weight(1));
            f.addView(focusLeft, Ui.wrap());
            f.setOnClickListener(v -> go(FOCUS));
            updateFocusLeft();
            ui.add(col, f, 14);
        }

        // Schedule: today's events from the tablet's calendars.
        int events = 0;
        if (Cal.shown(this)) {
            ui.flex(col, 40);
            String memo = Apps.memoPkg(this);
            ui.add(col, section("Schedule", memo != null ? "Memo" : null, v -> Apps.openPkg(this, memo),
                    Cal.allowed(this) ? "+ Event" : null, v -> Cal.add(this)), 28);
            if (!Cal.allowed(this)) {
                LinearLayout ask = ui.row();
                ask.setGravity(Gravity.CENTER_VERTICAL);
                ask.setPadding(0, ui.dp(8), 0, ui.dp(8));
                ask.addView(ui.icon(R.drawable.ic_cal, 22, ui.muted));
                TextView t = ui.text("  Show today's events from your calendar", 16, ui.serif, ui.muted);
                ask.addView(t, Ui.weight(1));
                ui.press(ask);
                ask.setOnClickListener(v -> Cal.ask(this));
                ask.setOnLongClickListener(v -> { hideCalendar(); return true; });
                ui.add(col, ask, 4);
            } else {
                List<Cal.Event> list = Cal.today(this);
                events = list.size();
                long t = System.currentTimeMillis();
                // Room for four (fewer on a small screen): finished events make way for what's still ahead.
                int room = homeFit >= 4 ? 2 : homeFit >= 1 ? 3 : 4;
                List<Cal.Event> keep = new ArrayList<>(list);
                for (int i = 0; i < keep.size() && keep.size() > room; ) {
                    Cal.Event e = keep.get(i);
                    if (!e.allDay && e.end < t) keep.remove(i); else i++;
                }
                int shownEv = 0;
                for (Cal.Event e : keep) {
                    if (shownEv >= room) break;
                    ui.add(col, eventRow(e, t), shownEv == 0 ? 6 : 0);
                    shownEv++;
                }
                if (list.isEmpty() && Cal.calendars(this).isEmpty()) {
                    // Allowed, but nothing syncs a calendar to this tablet yet (Boox's own Calendar is a notebook).
                    TextView none = muted("No calendar on this tablet yet. Tap to see how to add yours.");
                    none.setPadding(0, ui.dp(6), 0, ui.dp(6));
                    ui.press(none);
                    none.setOnClickListener(v -> SettingsActivity.open(this, "today"));
                    ui.add(col, none, 4);
                } else if (list.isEmpty()) ui.add(col, muted("Nothing in your calendar today."), 8);
                else if (list.size() > shownEv) {
                    ui.add(col, ui.link((list.size() - shownEv) + " more in Calendar", v -> Apps.openRole(this, Apps.CALENDAR)), 0);
                }
            }
        }

        // Tasks.
        ui.flex(col, 40);
        List<JSONObject> tasks = TaskSync.merged(this);
        TaskSync.refresh(this, false, err -> { if (TaskSync.changed) runOnUiThread(() -> { if (HOME.equals(tab)) render(); }); });
        ui.add(col, section("Tasks", "+ Add", v -> addTask()), 28);
        int open = 0;
        for (JSONObject t : tasks) if (!t.optBoolean("done")) open++;
        int shown = 0;
        int maxTasks = homeFit >= 6 ? 3 : homeFit >= 4 ? 4 : 5;
        for (JSONObject t : tasks) {
            if (shown >= maxTasks) break;
            if (t.optBoolean("done") && open >= maxTasks) continue;
            ui.add(col, taskRow(t), 0);
            shown++;
        }
        if (tasks.isEmpty()) {
            TextView none = muted("A clear page. Add a task, or let Ask plan your day.");
            none.setPadding(0, ui.dp(6), 0, ui.dp(6));
            ui.add(col, none, 2);
        } else if (open == 0) {
            ui.add(col, muted("All done. Well read, well written."), 6);
        } else if (tasks.size() > shown) {
            ui.add(col, ui.link((tasks.size() - shown) + " more", v -> allTasks()), 0);
        }
        if (TaskSync.needsSignIn(this)) {
            TextView out = muted("A task account is signed out. Settings → Tasks.");
            ui.press(out);
            out.setOnClickListener(v -> SettingsActivity.open(this, "tasks"));
            ui.add(col, out, 6);
        }

        // Continue reading: the last books, each with a small cover.
        List<JSONObject> recent = Store.list(this, Store.RECENT);
        ui.flex(col, 40);
        ui.add(col, section("Continue reading", "Library", v -> go(READ)), 28);
        if (recent.isEmpty()) {
            LinearLayout empty = ui.row();
            empty.setGravity(Gravity.CENTER_VERTICAL);
            CoverView cv = new CoverView(this, ui);
            cv.set("empty:", "Your next book", "");
            empty.addView(cv, new LinearLayout.LayoutParams(ui.dp(44), ui.dp(62)));
            TextView t = muted(!Library.hasFolders(this)
                    ? "Choose your books folder in Library, and the book you're reading will wait for you here."
                    : "Open a book from your library, and it will wait for you here.");
            t.setPadding(ui.dp(16), 0, 0, 0);
            empty.addView(t, Ui.weight(1));
            empty.setOnClickListener(v -> go(READ));
            ui.add(col, empty, 10);
        } else {
            int n = Math.min(homeFit >= 1 ? 1 : events > 1 ? 2 : 3, recent.size());
            for (int i = 0; i < n; i++) ui.add(col, bookLine(recent.get(i)), i == 0 ? 6 : 0);
        }

        // Progress: minutes read, written and focused.
        if (homeFit < 3) {
            ui.flex(col, 40);
            ui.add(col, section("Progress", null, null), 28);
            ui.add(col, today(), 12);
        }

        fitHome(sv);
        return outer;
    }

    /**
     * Today is one page, never a scroll: if it doesn't fit, it's drawn again with less
     * (fewer books, events and tasks; then without the shortcuts and Progress), before
     * anything reaches the screen.
     */
    private void fitHome(ScrollView sv) {
        sv.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                sv.getViewTreeObserver().removeOnPreDrawListener(this);
                View c = sv.getChildAt(0);
                if (c != null && HOME.equals(tab) && homeFit < 6 && c.getHeight() > sv.getHeight() + 2) {
                    homeFit++;
                    main.post(MainActivity.this::render);
                    return false;
                }
                return true;
            }
        });
    }

    /** A section heading with an optional link on the right. */
    private View section(String label, String link, View.OnClickListener l) {
        return section(label, null, null, link, l);
    }

    /** A section title, a thin faint line running on from it, then up to two small buttons. */
    private View section(String label, String link1, View.OnClickListener l1, String link, View.OnClickListener l) {
        LinearLayout r = ui.row();
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(ui.label(label), Ui.wrap());
        View line = new View(this);
        line.setBackgroundColor(ui.line);
        line.setAlpha(0.6f);
        r.addView(line, ui.margins(new LinearLayout.LayoutParams(0, Math.max(1, ui.dp(1)), 1f), 12, 0, 12, 0));
        if (link1 != null) r.addView(ui.link(link1, l1), ui.margins(Ui.wrap(), 0, 0, link != null ? 8 : 0, 0));
        if (link != null) r.addView(ui.link(link, l), Ui.wrap());
        return r;
    }

    private View inkHeight(View v, float dp) {
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(dp)));
        return v;
    }

    /** One event: time on the left, a small colour mark, the title. Past events fade. */
    private View eventRow(Cal.Event e, long now) {
        boolean past = !e.allDay && e.end < now;
        boolean nowOn = !e.allDay && e.begin <= now && e.end > now;
        LinearLayout r = ui.row();
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(ui.dp(40));
        String when = e.allDay ? "All day" : DateFormat.getTimeFormat(this).format(new Date(e.begin));
        LinearLayout tc = ui.col();
        tc.addView(ui.text(when, 15, nowOn ? ui.sansBold : ui.sans, past ? ui.muted : ui.fg));
        if (!e.allDay && e.end > e.begin) tc.addView(ui.text(duration(e.end - e.begin), 12.5f, ui.sans, ui.muted));
        r.addView(tc, new LinearLayout.LayoutParams(ui.dp(84), ViewGroup.LayoutParams.WRAP_CONTENT));
        View mark = new View(this);
        mark.setBackground(ui.box(0, 0, past ? ui.muted : nowOn ? ui.accent : ui.fg, 2));
        r.addView(mark, ui.margins(new LinearLayout.LayoutParams(ui.dp(3), ui.dp(22)), 0, 0, 14, 0));
        TextView t = ui.text(e.title, 18, ui.serif, past ? ui.muted : ui.fg);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(t, Ui.weight(1));
        if (nowOn) r.addView(ui.text("now", 13, ui.sansBold, ui.accent), Ui.wrap());
        ui.press(r);
        r.setOnClickListener(v -> Cal.open(this, e));
        return r;
    }

    /** "45 min", "1 h", "1 h 30". */
    private static String duration(long ms) {
        long m = Math.round(ms / 60_000.0);
        if (m < 60) return m + " min";
        return (m / 60) + " h" + (m % 60 == 0 ? "" : " " + (m % 60));
    }

    private void hideCalendar() {
        ui.dialog().setTitle("Hide Schedule?")
                .setMessage("You can bring it back in Settings → Home.")
                .setPositiveButton("Hide", (d, w) -> {
                    Store.prefs(this).edit().putBoolean("showCalendar", false).apply();
                    render();
                }).setNegativeButton("Cancel", null).show();
    }

    /** One quiet button: a line icon over a word. */
    private View action(int icon, String label, View.OnClickListener l) {
        LinearLayout c = ui.col();
        c.setGravity(Gravity.CENTER);
        c.setPadding(0, ui.dp(14), 0, ui.dp(12));
        ui.press(c, ui.box(ui.clay ? ui.line : ui.fg, ui.clay ? 1f : 1.3f, ui.card, 12));
        c.addView(ui.icon(icon, 24, ui.fg));
        TextView t = ui.text(label, 15, ui.sans, ui.fg);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        c.addView(t, ui.margins(Ui.wrap(), 0, 6, 0, 0));
        c.setOnClickListener(l);
        return c;
    }

    /** A book on Home: small cover, title, when you last opened it. */
    private View bookLine(JSONObject b) {
        LinearLayout r = ui.row();
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, ui.dp(7), 0, ui.dp(7));
        CoverView cv = new CoverView(this, ui);
        cv.set(b.optString("uri"), b.optString("title"), b.optString("ext"));
        r.addView(cv, new LinearLayout.LayoutParams(ui.dp(44), ui.dp(62)));
        LinearLayout t = ui.col();
        t.setPadding(ui.dp(16), 0, 0, 0);
        TextView title = ui.text(b.optString("title"), 20, ui.serif, ui.fg);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        t.addView(title);
        t.addView(ui.meta(b.optString("ext").toUpperCase(Locale.ROOT) + " · opened " + Store.ago(b.optLong("ts"))));
        r.addView(t, Ui.weight(1));
        ui.press(r);
        r.setOnClickListener(v -> openBook(b));
        r.setOnLongClickListener(v -> { forgetRecent(b); return true; });
        return r;
    }

    private Drawable appIconFor(String pkg) {
        if (pkg == null) return null;
        try {
            return getPackageManager().getApplicationIcon(pkg);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private void openRole(String role) {
        if (Apps.openRole(this, role)) return;
        ui.dialog().setTitle("Which app is your " + Apps.roleName(role).toLowerCase(Locale.ROOT) + "?")
                .setMessage("Choose it once; Margin remembers.")
                .setPositiveButton("Choose", (d, w) -> pickApp(Apps.roleName(role), p -> {
                    Apps.setRole(this, role, p);
                    Apps.clearCache();
                    Apps.openPkg(this, p);
                })).setNegativeButton("Cancel", null).show();
    }

    private void openBook(JSONObject b) {
        Library.open(this, b.optString("uri"), b.optString("title"), b.optString("ext"), b.optString("mime"));
    }

    private void forgetRecent(JSONObject b) {
        ui.dialog().setTitle(b.optString("title"))
                .setItems(new String[]{"Remove from Now reading"}, (d, w) -> {
                    Store.removeRecent(this, b.optString("uri"));
                    render();
                }).show();
    }

    private View taskRow(JSONObject t) {
        boolean done = t.optBoolean("done");
        LinearLayout r = ui.row();
        r.setMinimumHeight(ui.dp(50));
        boolean remote = t.optBoolean("remote");
        TextView box = ui.text(done ? "✓" : "", 14, ui.sansBold, ui.bg);
        box.setGravity(Gravity.CENTER);
        box.setBackground(ui.box(ui.fg, 1.5f, done ? ui.fg : ui.bg, 5));
        r.addView(box, new LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)));
        String ink = t.optString("ink");
        if (Ink.has(ink)) {
            Ink.Show is = new Ink.Show(this, ui);
            is.set(ink, done ? ui.muted : ui.fg, done);
            r.addView(is, ui.margins(new LinearLayout.LayoutParams(0, ui.dp(40), 1f), 12, 4, 0, 4));
        } else {
            TextView tx = ui.text(t.optString("text"), 18.5f, ui.serif, done ? ui.muted : ui.fg);
            if (done) tx.setPaintFlags(tx.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            tx.setPadding(ui.dp(16), ui.dp(8), 0, ui.dp(8));
            r.addView(tx, Ui.weight(1));
        }
        if (remote) {
            // Where a synced task lives: its list's name, small and grey.
            TextView tag = ui.text(t.optString("tag"), 12.5f, ui.sans, ui.muted);
            tag.setSingleLine(true);
            tag.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tag.setMaxWidth(ui.dp(140));
            tag.setPadding(ui.dp(10), 0, 0, 0);
            r.addView(tag, Ui.wrap());
        }
        ui.press(r);
        long id = t.optLong("id");
        r.setOnClickListener(v -> toggle(t));
        if (remote) {
            r.setOnLongClickListener(v -> {
                ui.dialog().setTitle(t.optString("text"))
                        .setItems(new String[]{"Edit", "Delete", "In " + t.optString("tag") + " · " + TaskSync.name(t.optString("provider"))},
                                (d, w) -> {
                                    if (w == 0) {
                                        EditText e = ui.field("Task", false);
                                        e.setText(t.optString("text"));
                                        textDialog("Edit task", e, s -> {
                                            if (s.trim().isEmpty()) return;
                                            TaskSync.rename(this, t, s.trim(), this::synced);
                                            render();
                                        });
                                    } else if (w == 1) {
                                        TaskSync.delete(this, t, this::synced);
                                        render();
                                    }
                                }).show();
                return true;
            });
            return r;
        }
        r.setOnLongClickListener(v -> {
            ui.dialog().setTitle(Ink.has(ink) ? "Task" : t.optString("text"))
                    .setItems(new String[]{"Edit", "Delete"}, (d, w) -> {
                        if (w == 0) editTask(t);
                        else { Store.deleteTask(this, id); render(); }
                    }).show();
            return true;
        });
        return r;
    }

    /** Ticks a task, Margin's own or a synced one. */
    private void toggle(JSONObject t) {
        if (t.optBoolean("remote")) TaskSync.toggle(this, t, this::synced);
        else Store.toggleTask(this, t.optLong("id"));
        render();
    }

    /** After a change at Google or Microsoft: say so only if it didn't work. */
    private void synced(String error) {
        if (error == null) return;
        runOnUiThread(() -> {
            Toast.makeText(this, error, Toast.LENGTH_LONG).show();
            TaskSync.refresh(this, true, e -> runOnUiThread(() -> { if (HOME.equals(tab)) render(); }));
        });
    }

    interface Entry { void got(String text, String ink); }

    /**
     * Asks for a line: on a writing pad when you use the pen, or typed.
     * The choice sticks, and each dialog can switch to the other.
     */
    private void entry(String title, String hint, String text, String ink, Entry done) {
        if (Ink.byHand(this)) handDialog(title, hint, text, ink, done);
        else typeDialog(title, hint, text, ink, done);
    }

    /** Stretches a dialog to the page's width, so a line of handwriting fits. */
    private void wide(AlertDialog d) {
        if (d.getWindow() == null) return;
        int w = getResources().getDisplayMetrics().widthPixels;
        d.getWindow().setLayout(Math.min(w - ui.dp(32), ui.dp(980)), ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private final Palm.Filter palm = new Palm.Filter();

    private void handDialog(String title, String hint, String text, String ink, Entry done) {
        LinearLayout box = ui.col();
        // Room above the dialog's buttons, so the pen row never crowds them.
        box.setPadding(ui.dp(20), ui.dp(4), ui.dp(20), ui.dp(18));
        Ink.Pad pad = new Ink.Pad(this, ui, ink);
        box.addView(pad, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(76)));
        box.addView(ui.meta(hint), ui.margins(Ui.fill(), 0, 6, 0, 0));
        // A slim pen row: colour, eraser, undo, clear. The same pen as the journal's pen box.
        LinearLayout tools = ui.row();
        tools.setGravity(Gravity.CENTER_VERTICAL);
        View eraser = ui.iconButton(R.drawable.ic_eraser, "Eraser", null);
        View undo = ui.iconButton(R.drawable.ic_undo, "Undo", null);
        LinearLayout dots = ui.row();
        dots.setGravity(Gravity.CENTER_VERTICAL);
        Runnable[] sync = new Runnable[1];
        sync[0] = () -> {
            int pen = Pens.pen(this);
            dots.removeAllViews();
            for (int i = 0; i < Pens.COLOR_NAMES.length; i++) {
                final int ci = i;
                boolean on = !pad.erasing() && Pens.color(pen) == i;
                dots.addView(Pens.swatch(this, ui, Pens.colorValue(ui, i), 20, on, Pens.COLOR_NAMES[i], v -> {
                    Pens.setPen(this, Pens.make(ci, Pens.size(Pens.pen(this)), false));
                    pad.setErasing(false);
                    sync[0].run();
                }), ui.margins(new LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)), 0, 0, 2, 0));
            }
            eraser.setBackground(pad.erasing() ? ui.box(ui.fg, 2.5f, ui.bg, 22) : ui.box(ui.line, 1f, ui.bg, 22));
            undo.setAlpha(pad.canUndo() ? 1f : 0.35f);
        };
        eraser.setOnClickListener(v -> { pad.setErasing(!pad.erasing()); sync[0].run(); });
        undo.setOnClickListener(v -> { pad.undo(); sync[0].run(); });
        pad.changed = () -> sync[0].run();
        sync[0].run();
        tools.addView(dots, Ui.wrap());
        tools.addView(eraser, ui.margins(new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)), 6, 0, 6, 0));
        tools.addView(undo, ui.margins(new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)), 0, 0, 6, 0));
        tools.addView(new android.widget.Space(this), Ui.weight(1));
        tools.addView(ui.link("Clear", v -> { pad.clear(); sync[0].run(); }), Ui.wrap());
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setFillViewport(true);
        hs.addView(tools, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(hs, ui.margins(Ui.fill(), 0, 8, 0, 0));
        AlertDialog d = ui.dialog().setTitle(title).setView(box)
                .setPositiveButton("Save", (x, w) -> {
                    String s = pad.encode();
                    done.got(Ink.has(s) ? "" : text, s);
                })
                .setNeutralButton("Type instead", (x, w) -> {
                    Ink.setByHand(this, false);
                    typeDialog(title, hint, text, "", done);
                })
                .setNegativeButton("Cancel", null).show();
        Palm.guard(d);
        wide(d);
    }

    private void typeDialog(String title, String hint, String text, String ink, Entry done) {
        EditText e = ui.field(hint, false);
        e.setImeOptions(EditorInfo.IME_ACTION_DONE);
        e.setText(text);
        e.setSelection(e.getText().length());
        FrameLayout f = new FrameLayout(this);
        f.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(18));
        f.addView(e);
        AlertDialog d = ui.dialog().setTitle(title).setView(f)
                .setPositiveButton("Save", (x, w) -> done.got(e.getText().toString().trim(), ""))
                .setNeutralButton("Write by hand", (x, w) -> {
                    Ink.setByHand(this, true);
                    handDialog(title, hint, e.getText().toString(), ink, done);
                })
                .setNegativeButton("Cancel", null).create();
        e.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_DONE) {
                done.got(e.getText().toString().trim(), "");
                d.dismiss();
                return true;
            }
            return false;
        });
        if (d.getWindow() != null) {
            d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        d.show();
        wide(d);
        e.requestFocus();
    }

    private void editIntention() {
        String day = Store.dayKey(System.currentTimeMillis());
        SharedPreferences p = Store.prefs(this);
        entry("Intention", "What matters most today?", p.getString("intention_" + day, ""),
                p.getString("intentionInk_" + day, ""), (text, ink) -> {
                    p.edit().putString("intention_" + day, text).putString("intentionInk_" + day, ink).apply();
                    Scribe.intention(this, day, ink);
                    render();
                });
    }

    private void addTask() {
        entry("New task", "What needs doing?", "", "", (text, ink) -> {
            String target = TaskSync.target(this);
            if (!target.isEmpty() && !Ink.has(ink) && !text.isEmpty() && TaskSync.account(this, target.split("\\|", 2)[0]) != null) {
                String[] tg = target.split("\\|", 2);
                TaskSync.add(this, tg[0], tg[1], text, err -> runOnUiThread(() -> {
                    if (err != null) {
                        Store.addTask(this, text, "");
                        Toast.makeText(this, err + " Kept it in Margin.", Toast.LENGTH_LONG).show();
                    }
                    if (HOME.equals(tab)) render();
                }));
                return;
            }
            long id = Store.addTask(this, text, ink);
            Scribe.task(this, id, ink, null);
            render();
        });
    }

    private void editTask(JSONObject t) {
        entry("Edit task", "Task", t.optString("text"), t.optString("ink"), (text, ink) -> {
            if (text.isEmpty() && !Ink.has(ink)) return;
            List<JSONObject> all = Store.list(this, Store.TASKS);
            for (JSONObject o : all) {
                if (o.optLong("id") == t.optLong("id")) {
                    try {
                        o.put("text", text.isEmpty() ? Store.HAND_TASK : text);
                        if (Ink.has(ink)) o.put("ink", ink); else o.remove("ink");
                        if (Ink.has(ink)) Scribe.task(this, o.optLong("id"), ink, null);
                    } catch (Exception ignored) {}
                }
            }
            Store.save(this, Store.TASKS, all);
            render();
        });
    }

    private void allTasks() {
        List<JSONObject> tasks = TaskSync.merged(this);
        String[] items = new String[tasks.size()];
        boolean[] checked = new boolean[tasks.size()];
        for (int i = 0; i < tasks.size(); i++) {
            items[i] = tasks.get(i).optString("text");
            checked[i] = tasks.get(i).optBoolean("done");
        }
        ui.dialog().setTitle("Tasks")
                .setMultiChoiceItems(items, checked, (d, w, on) -> toggle(tasks.get(w)))
                .setPositiveButton("Done", null)
                .setNeutralButton("Add", (d, w) -> addTask())
                .setOnDismissListener(d -> render())
                .show();
    }

    interface Text { void got(String s); }

    void textDialog(String title, EditText e, Text done) {
        FrameLayout f = new FrameLayout(this);
        f.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(18));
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
        if (d.getWindow() != null) {
            d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        d.show();
        e.requestFocus();
    }

    private void updateClock() {
        String now = DateFormat.getTimeFormat(this).format(new Date());
        if (clock != null) clock.setText(now);
        if (railTime != null) railTime.setText(now);
    }

    private Intent lastBattery;

    /** Wi-Fi comes and goes: redraw the corner of Home when it does. */
    private final android.net.ConnectivityManager.NetworkCallback netWatch = new android.net.ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(android.net.Network n) { main.post(MainActivity.this::netChanged); }
        @Override public void onLost(android.net.Network n) { main.postDelayed(MainActivity.this::netChanged, 300); }
        @Override public void onCapabilitiesChanged(android.net.Network n, android.net.NetworkCapabilities c) { main.post(MainActivity.this::netChanged); }
    };

    private void netChanged() {
        if (lastBattery != null) showBattery(lastBattery);
    }

    private void showBattery(Intent i) {
        if (battery == null && railStat == null) return;
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        if (level < 0) return;
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
        lastBattery = i;
        String net = Ui.network(this);
        int pct = level * 100 / Math.max(1, scale);
        if (battery != null) battery.setText((net.isEmpty() ? "" : net + " · ") + pct + "%" + (charging ? " · charging" : ""));
        if (railStat != null) railStat.setText((net.isEmpty() ? "" : net + "\n") + pct + "%" + (charging ? " ⚡" : ""));
    }

    private void updateFocusLeft() {
        if (focusLeft == null) return;
        long m = (Focus.remainingMs(this) + 59_999) / 60_000;
        if (FOCUS.equals(tab)) focusLeft.setText(String.valueOf(m));
        else focusLeft.setText(m + " min left");
    }

    // ---- library ------------------------------------------------------------

    private View readPage() {
        LinearLayout col = ui.col();
        boolean has = Library.hasFolders(this);
        String reader = Apps.rolePkg(this, Apps.READER);
        col.addView(header("Library", has ? ui.link("Folders", v -> foldersDialog()) : null), Ui.fill());

        if (!has) {
            LinearLayout shelf = ui.row();
            shelf.setGravity(Gravity.BOTTOM);
            String[] t = {"Your books", "Notes in the margin", "One page at a time"};
            for (int i = 0; i < 3; i++) {
                CoverView cv = new CoverView(this, ui);
                cv.set("empty:" + i, t[i], "");
                shelf.addView(cv, ui.margins(new LinearLayout.LayoutParams(ui.dp(96), ui.dp(134)), 0, 0, 14, 0));
            }
            ui.add(col, shelf, 18);
            ui.add(col, ui.body("Choose the folder that holds your books. Margin shows their covers here "
                    + "and opens each one in " + (reader != null ? Apps.label(this, reader) : "your reader") + "."), 26);
            ui.add(col, ui.solid("Choose your books folder", v -> pickFolder()), 22);
            ui.add(col, ui.meta("On Boox this is usually the Books folder. Margin only sees the folders you choose."), 10);
            LinearLayout links = ui.row();
            if (reader != null) links.addView(ui.link("Open " + Apps.label(this, reader), v -> Apps.openRole(this, Apps.READER)), Ui.wrap());
            links.addView(new android.widget.Space(this), Ui.weight(1));
            links.addView(ui.link("Boox Library", v -> openRole(Apps.LIBRARY)), Ui.wrap());
            ui.add(col, links, 18);
            return col;
        }

        LinearLayout tools = ui.row();
        EditText q = ui.field("Search", false);
        q.setText(readQuery);
        q.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        tools.addView(q, Ui.weight(1));
        ui.add(col, tools, 0);

        LinearLayout sorts = ui.row();
        String[][] s = {{"recent", "Recent"}, {"title", "A–Z"}, {"added", "New"}};
        for (String[] o : s) {
            sorts.addView(ui.chip(o[1], o[0].equals(readSort), v -> { readSort = o[0]; render(); }),
                    ui.margins(Ui.wrap(), 0, 0, 8, 0));
        }
        sorts.addView(new android.widget.Space(this), Ui.weight(1));
        if (reader != null) sorts.addView(ui.link(Apps.label(this, reader), v -> Apps.openRole(this, Apps.READER)), Ui.wrap());
        ui.add(col, sorts, 12);

        // Twelve books a page: 4 × 3 standing up, 6 × 2 on a wide screen.
        boolean wide = getResources().getConfiguration().screenWidthDp > getResources().getConfiguration().screenHeightDp;
        final int cols = wide ? 6 : 4;
        Pager<List<JSONObject>> p = new Pager<>(this, ui, 0);
        p.setFixedRows(12 / cols);
        pager = p;
        p.setEmpty(scanning ? "Looking for books…" : "No books found in your folders yet.");
        col.addView(p, ui.margins(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f), 0, 16, 0, 0));

        Runnable fill = () -> {
            List<JSONObject> books = Library.cached(this);
            String needle = readQuery.trim().toLowerCase(Locale.ROOT);
            if (!needle.isEmpty()) {
                List<JSONObject> f = new ArrayList<>();
                for (JSONObject b : books) if (b.optString("title").toLowerCase(Locale.ROOT).contains(needle)) f.add(b);
                books = f;
            }
            Library.sort(books, readSort, this);
            List<List<JSONObject>> rows = new ArrayList<>();
            for (int i = 0; i < books.size(); i += cols) rows.add(books.subList(i, Math.min(books.size(), i + cols)));
            p.set(rows, r -> bookRow(r, cols));
        };
        fill.run();
        q.addTextChangedListener(new Watcher(t -> { readQuery = t; p.reset(); fill.run(); }));
        col.setPadding(0, 0, 0, ui.dp(8));

        long last = Store.prefs(this).getLong("libraryScanned", 0);
        if (System.currentTimeMillis() - last > 15 * 60_000L && !Library.folders(this).isEmpty()) scan(false);
        return col;
    }

    private View bookRow(List<JSONObject> books, int cols) {
        LinearLayout r = ui.row();
        r.setGravity(Gravity.TOP);
        for (int i = 0; i < cols; i++) {
            LinearLayout cell = ui.col();
            if (i < books.size()) {
                JSONObject b = books.get(i);
                CoverView cv = new CoverView(this, ui);
                cv.set(b.optString("uri"), b.optString("title"), b.optString("ext"));
                // The cover takes the room the row has left after the title.
                cell.addView(cv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
                TextView t = ui.text(b.optString("title"), 14, ui.serif, ui.fg);
                t.setMaxLines(2);
                t.setEllipsize(TextUtils.TruncateAt.END);
                cell.addView(t, ui.margins(Ui.fill(), 0, 6, 0, 0));
                cell.setOnClickListener(v -> openBook(b));
                cell.setOnLongClickListener(v -> {
                    ui.dialog().setTitle(b.optString("title"))
                            .setMessage(b.optString("ext").toUpperCase(Locale.ROOT)
                                    + (b.optString("folder").isEmpty() ? "" : " · " + b.optString("folder")))
                            .setPositiveButton("Open", (d, w) -> openBook(b))
                            .setNeutralButton("Open with…", (d, w) -> openWith(b))
                            .setNegativeButton("Close", null).show();
                    return true;
                });
            }
            r.addView(cell, ui.margins(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f),
                    i == 0 ? 0 : 9, 0, i == cols - 1 ? 0 : 9, 12));
        }
        return r;
    }

    private void openWith(JSONObject b) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(Uri.parse(b.optString("uri")), Library.mimeFor(b.optString("ext"), b.optString("mime")));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(i, "Open with"));
            Store.addRecent(this, b.optString("uri"), b.optString("title"), b.optString("ext"));
        } catch (Exception e) {
            Toast.makeText(this, "No app can open this", Toast.LENGTH_SHORT).show();
        }
    }

    private void scan(boolean manual) {
        if (scanning) return;
        scanning = true;
        if (manual) Toast.makeText(this, "Looking for books…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try { Library.scan(this); } catch (RuntimeException ignored) {}
            runOnUiThread(() -> {
                scanning = false;
                if (READ.equals(tab) && !isFinishing() && !isDestroyed()) render();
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
                        .setMessage("Stop showing books from this folder? The files stay where they are.")
                        .setPositiveButton("Remove", (x, y) -> {
                            Library.forgetFolder(this, folders.get(w));
                            scan(false);
                            render();
                        }).setNegativeButton("Keep", null).show())
                .setPositiveButton("Add a folder", (d, w) -> pickFolder())
                .setNeutralButton("Refresh books and covers", (d, w) -> {
                    Toast.makeText(this, "Looking for books and covers…", Toast.LENGTH_SHORT).show();
                    new Thread(() -> {
                        List<org.json.JSONObject> books;
                        try { books = Library.scan(this); } catch (RuntimeException e) { books = Library.cached(this); }
                        final List<org.json.JSONObject> fb = books;
                        runOnUiThread(() -> Covers.refresh(this, fb, (found, total) -> {
                            if (isFinishing() || isDestroyed()) return;
                            Toast.makeText(this, total + " books · " + found + " with a cover", Toast.LENGTH_LONG).show();
                            if (READ.equals(tab)) render();
                        }));
                    }, "margin-refresh").start();
                })
                .setNegativeButton("Close", null).show();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == Cal.REQUEST) render();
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

    // ---- notes --------------------------------------------------------------

    private View writePage() {
        LinearLayout col = ui.col();
        col.addView(header("Notes", ui.link("Export", v -> Backup.exportNotes(this))), Ui.fill());

        // Handwriting first: Boox Notes.
        String notesLabel = Apps.roleLabel(this, Apps.NOTES);
        LinearLayout big = ui.row();
        big.setPadding(ui.dp(22), ui.dp(22), ui.dp(22), ui.dp(22));
        ui.press(big, ui.box(ui.clay ? ui.line : ui.fg, ui.clay ? 1f : 1.5f, ui.card, 12));
        big.addView(ui.icon(R.drawable.ic_nav_write, 40, ui.fg));
        LinearLayout bt = ui.col();
        bt.setPadding(ui.dp(20), 0, 0, 0);
        bt.addView(ui.text("Notebook", 24, ui.serif, ui.fg));
        bt.addView(ui.meta("Opens " + notesLabel));
        big.addView(bt, Ui.weight(1));
        big.addView(ui.text("›", 30, ui.serif, ui.muted));
        big.setOnClickListener(v -> openRole(Apps.NOTES));
        ui.add(col, big, 4);

        LinearLayout two = ui.row();
        two.addView(card(R.drawable.ic_type, "Quick note", "Type on paper", v -> NoteActivity.newNote(this, "note")),
                ui.margins(Ui.weight(1), 0, 0, 7, 0));
        two.addView(card(R.drawable.ic_journal, "Journal", "Today's page", v -> NoteActivity.journal(this)),
                ui.margins(Ui.weight(1), 7, 0, 0, 0));
        ui.add(col, two, 14);

        List<JSONObject> notes = Store.notes(this);
        if (notes.isEmpty()) {
            ui.add(col, ui.meta("Typed notes, your journal and highlights you save from any app appear here."), 24);
            return col;
        }
        ui.add(col, ui.label("Your notes"), 30);
        ui.add(col, ui.rule(1), 8);
        Pager<JSONObject> p = new Pager<>(this, ui, 74);
        pager = p;
        col.addView(p, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        p.set(notes, this::noteRow);
        col.setPadding(0, 0, 0, ui.dp(8));
        return col;
    }

    private View card(int icon, String title, String sub, View.OnClickListener l) {
        LinearLayout c = ui.row();
        c.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16));
        ui.press(c, ui.box(ui.line, 1f, ui.card, 12));
        c.addView(ui.icon(icon, 28, ui.fg));
        LinearLayout t = ui.col();
        t.setPadding(ui.dp(14), 0, 0, 0);
        t.addView(ui.text(title, 18, ui.serif, ui.fg));
        t.addView(ui.meta(sub));
        c.addView(t, Ui.weight(1));
        c.setOnClickListener(l);
        return c;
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
            focusLeft = ui.text("", 150, ui.serif, ui.fg);
            focusLeft.setIncludeFontPadding(false);
            c.addView(focusLeft, ui.margins(Ui.wrap(), 0, 28, 0, 0));
            updateFocusLeft();
            long end = sp.getLong("focusEnd", 0);
            c.addView(ui.meta("minutes left · ends at " + DateFormat.getTimeFormat(this).format(new Date(end))), Ui.wrap());
            ui.add(col, c, 30);
            String k = Focus.kind(this);
            if ("read".equals(k)) ui.add(col, ui.solid("Open " + Apps.roleShort(this, Apps.READER), v -> Apps.openRole(this, Apps.READER)), 44);
            else if ("write".equals(k)) ui.add(col, ui.solid("Open " + Apps.roleLabel(this, Apps.NOTES), v -> openRole(Apps.NOTES)), 44);
            else if (!Focus.pkg(this).isEmpty()) ui.add(col, ui.solid("Open " + Apps.label(this, Focus.pkg(this)), v -> openApp(Focus.pkg(this))), 44);
            ui.add(col, ui.button("End session", v -> ui.dialog().setMessage("End this focus session now?")
                    .setPositiveButton("End it", (d, w) -> { Focus.finish(this, false); render(); })
                    .setNegativeButton("Keep going", null).show()), 12);
            ui.add(col, ui.meta("Apps stay one extra step away until the timer ends."), 14);
            return sv;
        }

        if (focusMinutes == 0) focusMinutes = sp.getInt("focusLastMinutes", 25);
        // Three big choices with icons.
        LinearLayout kinds = ui.row();
        String other = focusPkg.isEmpty() ? "Other" : Apps.label(this, focusPkg);
        Object[][] ks = {{"read", "Reading", R.drawable.ic_nav_read}, {"write", "Writing", R.drawable.ic_nav_write},
                {"other", other, R.drawable.ic_nav_apps}};
        for (int i = 0; i < ks.length; i++) {
            final String key = (String) ks[i][0];
            boolean on = key.equals(focusKind);
            LinearLayout c = ui.col();
            c.setGravity(Gravity.CENTER);
            c.setPadding(ui.dp(8), ui.dp(18), ui.dp(8), ui.dp(16));
            c.setBackground(on ? ui.box(ui.clay ? ui.accent : ui.fg, 2.5f, ui.bg, 12) : ui.box(ui.line, 1f, ui.card, 12));
            c.addView(ui.icon((Integer) ks[i][2], 30, on ? ui.fg : ui.muted));
            TextView l = ui.text((String) ks[i][1], 16, on ? ui.sansBold : ui.sans, on ? ui.fg : ui.muted);
            l.setSingleLine(true);
            l.setEllipsize(TextUtils.TruncateAt.END);
            c.addView(l, ui.margins(Ui.wrap(), 0, 8, 0, 0));
            c.setClickable(true);
            c.setOnClickListener(v -> {
                focusKind = key;
                if ("other".equals(key)) pickApp("Focus on which app?", p -> { focusPkg = p; render(); });
                else render();
            });
            kinds.addView(c, ui.margins(Ui.weight(1), i == 0 ? 0 : 6, 0, i == ks.length - 1 ? 0 : 6, 0));
        }
        ui.flex(col, 56);
        ui.add(col, kinds, 6);

        LinearLayout mins = ui.row();
        mins.setGravity(Gravity.CENTER);
        for (int m : new int[]{15, 25, 45, 60, 90}) {
            mins.addView(ui.chip(m + "", m == focusMinutes, v -> { focusMinutes = m; render(); }),
                    ui.margins(Ui.wrap(), 4, 0, 4, 0));
        }
        ui.flex(col, 40);
        ui.add(col, mins, 22);
        TextView mm = ui.meta("minutes");
        mm.setGravity(Gravity.CENTER);
        ui.add(col, mm, 4);

        ui.flex(col, 32);
        ui.add(col, ui.solid("Start", v -> startFocus()), 22);

        boolean dnd = sp.getBoolean("focusDnd", false) && Focus.dndAllowed(this);
        TextView dn = ui.link(dnd ? "Do Not Disturb: on" : "Do Not Disturb: off", v -> {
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
        ((LinearLayout.LayoutParams) dn.getLayoutParams()).gravity = Gravity.CENTER_HORIZONTAL;
        ui.add(col, dn, 12);

        // Today and the week, as pictures.
        ui.flex(col, 110);
        ui.add(col, ui.label("Progress today"), 30);
        ui.add(col, ui.rule(1), 8);
        ui.add(col, today(), 14);
        ui.flex(col, 110);
        ui.add(col, ui.label("Last 7 days, minutes of focus"), 30);
        ui.add(col, weekBars(Focus.week(this)), 12);
        ui.flex(col, 60);
        return sv;
    }

    private View today() {
        SharedPreferences p = Store.prefs(this);
        int goalRead = p.getInt("goalRead", 30), goalWrite = p.getInt("goalWrite", 15);
        int[] focus = Focus.stats(this);
        LinearLayout row = ui.row();
        row.setGravity(Gravity.TOP);
        if (Usage.allowed(this)) {
            int[] u = Usage.today(this);
            row.addView(meter("Read", u[0], goalRead), ui.margins(Ui.weight(1), 0, 0, 10, 0));
            row.addView(meter("Write", u[1], goalWrite), ui.margins(Ui.weight(1), 10, 0, 10, 0));
        } else {
            LinearLayout cta = ui.col();
            cta.addView(ui.text("Count minutes read and written", 15.5f, ui.sansBold, ui.fg));
            cta.addView(ui.meta("Needs Usage access. Stays on this tablet."));
            cta.setPadding(0, ui.dp(4), ui.dp(10), ui.dp(4));
            ui.press(cta);
            cta.setOnClickListener(v -> {
                try { startActivity(Usage.settingsIntent(this)); }
                catch (Exception e) { startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); }
            });
            row.addView(cta, Ui.weight(2));
        }
        LinearLayout f = ui.col();
        f.addView(ui.text(focus[1] + " min", 24, ui.serif, ui.fg));
        f.addView(ui.meta(focus[0] == 1 ? "1 focus session" : focus[0] + " focus sessions"));
        f.setPadding(ui.dp(10), 0, 0, 0);
        row.addView(f, Ui.weight(1));
        return row;
    }

    private View meter(String name, int value, int goal) {
        LinearLayout m = ui.col();
        LinearLayout top = ui.row();
        top.setGravity(Gravity.BOTTOM);
        top.addView(ui.text(value + "", 24, ui.serif, ui.fg));
        top.addView(ui.meta("  / " + goal + " min"));
        m.addView(top);
        LinearLayout bar = ui.row();
        bar.setBackground(ui.box(ui.line, 1, ui.bg, 4));
        bar.setPadding(ui.dp(2), ui.dp(2), ui.dp(2), ui.dp(2));
        float frac = goal <= 0 ? 0 : Math.min(1f, value / (float) goal);
        View fill = new View(this);
        fill.setBackground(ui.box(0, 0, frac >= 1f ? ui.accent : ui.fg, 3));
        bar.addView(fill, new LinearLayout.LayoutParams(0, ui.dp(6), frac));
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, ui.dp(6), 1f - frac));
        m.addView(bar, ui.margins(Ui.fill(), 0, 6, 0, 4));
        m.addView(ui.meta(name + (frac >= 1f ? " · goal met" : "")));
        return m;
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
            c.addView(ui.meta(mins[i] > 0 ? String.valueOf(mins[i]) : ""), Ui.wrap());
            View bar = new View(this);
            bar.setBackground(ui.box(0, 0, i == 6 ? ui.accent : ui.fg, 3));
            int h = Math.max(ui.dp(3), (int) (ui.dp(90) * (mins[i] / (float) max)));
            c.addView(bar, new LinearLayout.LayoutParams(ui.dp(18), h));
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
        render();
        if ("read".equals(focusKind)) Apps.openRole(this, Apps.READER);
        else if ("write".equals(focusKind)) openRole(Apps.NOTES);
        else if (!pkg.isEmpty()) Apps.openPkg(this, pkg);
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
            ui.flex(col, 60);
            ui.add(col, ui.icon(R.drawable.ic_nav_ask, 40, ui.accent), 8);
            ui.add(col, ui.body("Margin's AI plans your day, tidies your notes, explains what you're "
                    + "reading and helps you reflect. It uses your own account with the provider you choose."), 8);
            ui.add(col, ui.solid("Set up AI", v -> SettingsActivity.open(this, "ai")), 22);
            ui.add(col, ui.meta("Claude, OpenAI, Gemini, OpenRouter, or a model on your own computer. Your key "
                    + "is encrypted on this tablet and only ever sent to that provider."), 12);
            ui.add(col, ui.meta("Tip: select text in any app and choose “Ask Margin” to explain, summarise "
                    + "or save it."), 18);
            ui.flex(col, 400);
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
        if (chat.isEmpty()) {
            // A quiet middle instead of an empty page.
            ui.flex(talk, 400);
            LinearLayout hint = ui.col();
            hint.setGravity(Gravity.CENTER_HORIZONTAL);
            hint.addView(ui.icon(R.drawable.ic_nav_ask, 34, ui.accent));
            TextView ht = ui.text("Ask about your day, a book or an idea.", 19, ui.serifItalic, ui.muted);
            ht.setGravity(Gravity.CENTER);
            hint.addView(ht, ui.margins(Ui.wrap(), 0, 12, 0, 0));
            ui.add(talk, hint, 0);
            ui.flex(talk, 400);
        }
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
                    Toast.makeText(this, "Added to Tasks", Toast.LENGTH_SHORT).show();
                }), ui.margins(Ui.wrap(), 16, 0, 0, 0));
            }
            acts.addView(new android.widget.Space(this), Ui.weight(1));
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
                for (JSONObject t : TaskSync.merged(this)) if (!t.optBoolean("done")) ctx.append("- ").append(t.optString("text")).append("\n");
                List<Cal.Event> evs = Cal.today(this);
                if (!evs.isEmpty()) {
                    ctx.append("My calendar today (fixed, plan around it):\n");
                    for (Cal.Event e : evs) {
                        ctx.append("- ").append(e.allDay ? "all day" : DateFormat.getTimeFormat(this).format(new Date(e.begin))
                                + "–" + DateFormat.getTimeFormat(this).format(new Date(e.end))).append(": ").append(e.title).append("\n");
                    }
                }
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
                for (JSONObject t : TaskSync.merged(this)) if (t.optBoolean("done")) ctx.append("- ").append(t.optString("text")).append("\n");
                ctx.append("Still open:\n");
                for (JSONObject t : TaskSync.merged(this)) if (!t.optBoolean("done")) ctx.append("- ").append(t.optString("text")).append("\n");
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
        Apps.clearCache();
        if ((APPS.equals(tab) || HOME.equals(tab)) && content != null && !isFinishing()) render();
    }

    private View appsPage() {
        LinearLayout col = ui.col();
        if (appCache == null) appCache = Apps.load(this);
        col.addView(header("Apps", ui.meta(appCache.size() + " apps")), Ui.fill());
        EditText q = ui.field("Find an app", false);
        q.setText(appQuery);
        q.setImeOptions(EditorInfo.IME_ACTION_GO);
        ui.add(col, q, 0);

        final int cols = Math.max(3, Math.min(6, columnDp() / 112));
        Pager<List<Apps.App>> p = new Pager<>(this, ui, 112);
        pager = p;
        col.addView(p, ui.margins(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f), 0, 14, 0, 0));
        Runnable fill = () -> {
            String needle = appQuery.trim().toLowerCase(Locale.ROOT);
            List<Apps.App> list = new ArrayList<>();
            for (Apps.App a : appCache) if (needle.isEmpty() || a.label.toLowerCase(Locale.ROOT).contains(needle)) list.add(a);
            List<List<Apps.App>> rows = new ArrayList<>();
            for (int i = 0; i < list.size(); i += cols) rows.add(list.subList(i, Math.min(list.size(), i + cols)));
            p.set(rows, r -> appRow(r, cols));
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
        bottom.addView(new android.widget.Space(this), Ui.weight(1));
        if (Boox.stockHome(this) != null) {
            bottom.addView(ui.link(Boox.isBoox(this) ? "Boox home" : "Other home", v -> Boox.openStockHome(this)),
                    ui.margins(Ui.wrap(), 0, 0, 16, 0));
        }
        if (hidden > 0) bottom.addView(ui.link("Hidden (" + hidden + ")", v -> hiddenDialog()), ui.margins(Ui.wrap(), 0, 0, 16, 0));
        bottom.addView(ui.link("Android settings", v -> {
            try { startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
            catch (Exception ignored) {}
        }), Ui.wrap());
        ui.add(col, bottom, 2);
        col.setPadding(0, 0, 0, ui.dp(4));
        return col;
    }

    private View appRow(List<Apps.App> apps, int cols) {
        LinearLayout r = ui.row();
        r.setGravity(Gravity.TOP);
        for (int i = 0; i < cols; i++) {
            LinearLayout cell = ui.col();
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(ui.dp(2), ui.dp(12), ui.dp(2), ui.dp(4));
            if (i < apps.size()) {
                Apps.App a = apps.get(i);
                Drawable d = null;
                try {
                    d = getSystemService(LauncherApps.class).resolveActivity(
                            new Intent(Intent.ACTION_MAIN).setComponent(a.cn).addCategory(Intent.CATEGORY_LAUNCHER), a.user)
                            .getIcon(0);
                } catch (Exception ignored) {}
                if (d == null) d = appIconFor(a.pkg);
                cell.addView(ui.appIcon(d, 46));
                TextView t = ui.text(a.label, 13, ui.sans, ui.fg);
                t.setGravity(Gravity.CENTER);
                t.setMaxLines(2);
                t.setEllipsize(TextUtils.TruncateAt.END);
                cell.addView(t, ui.margins(Ui.fill(), 0, 8, 0, 0));
                ui.press(cell);
                cell.setOnClickListener(v -> Apps.open(this, a));
                cell.setOnLongClickListener(v -> { appMenu(a); return true; });
            }
            r.addView(cell, Ui.weight(1));
        }
        return r;
    }

    private void appMenu(Apps.App a) {
        String k = Apps.kind(this, a.pkg);
        String[] items = {
                "read".equals(k) ? "✓ Counts as reading" : "Counts as reading",
                "write".equals(k) ? "✓ Counts as writing" : "Counts as writing",
                k.isEmpty() ? "✓ Doesn't count" : "Doesn't count",
                "Hide from Apps",
                "App info"};
        ui.dialog().setTitle(a.label).setItems(items, (d, w) -> {
            switch (w) {
                case 0: Apps.setKind(this, a.pkg, "read"); break;
                case 1: Apps.setKind(this, a.pkg, "write"); break;
                case 2: Apps.setKind(this, a.pkg, ""); break;
                case 3: Apps.setHidden(this, a.pkg, true); appCache = null; break;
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
