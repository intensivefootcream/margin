package app.margin;

import android.app.Activity;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** All settings on one quiet page. */
public class SettingsActivity extends Activity {
    private static final int REQ_FOLDER = 30, REQ_HOME = 31;

    private Ui ui;
    private SharedPreferences p;
    private ScrollView sv;
    private final Map<String, View> sections = new HashMap<>();
    private final Map<String, String> names = new HashMap<>();
    /** The one group this page shows; null shows the list of groups. */
    private String jumpTo;
    private String aiProvider;

    static void open(Activity a, String section) {
        a.startActivity(new Intent(a, SettingsActivity.class).putExtra("section", section));
        a.overridePendingTransition(0, 0);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        p = Store.prefs(this);
        jumpTo = legacy(getIntent().getStringExtra("section"));
        aiProvider = Ai.provider(this);
        String action = getIntent().getStringExtra("action");
        if (b == null && "notes".equals(action)) {
            jumpTo = "backup";
            startActivityForResult(Backup.createIntent("Margin notes.md", "text/markdown"), Backup.REQ_NOTES);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Ui.tuckNavigation(this);
        build();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(0, 0);
    }

    private void rebuild() {
        int y = sv == null ? 0 : sv.getScrollY();
        build();
        sv.post(() -> sv.scrollTo(0, y));
    }

    private void build() {
        ui = new Ui(this);
        ui.apply(this);
        sections.clear();
        sv = ui.scroll();
        sv.setFitsSystemWindows(true);
        LinearLayout col = ui.col();
        col.setPadding(0, 0, 0, ui.dp(48));
        sv.addView(col);

        LinearLayout bar = ui.row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, ui.dp(20), 0, ui.dp(4));
        TextView pageTitle = ui.title("Settings");
        bar.addView(pageTitle, Ui.weight(1));
        bar.addView(ui.link("Done", v -> finish()), Ui.wrap());
        col.addView(bar, Ui.fill());

        if (jumpTo == null) {
            index(col);
            setContentView(ui.page(sv, 680));
            return;
        }

        // Today: you, your day, your goals.
        section(col, "today", "Today");
        String who = p.getString("userName", "").trim();
        ui.add(col, valueRow("Your name", who.isEmpty() ? "Not set" : who, "Today says good morning to you by name.",
                v -> nameDialog()), 4);
        ui.add(col, toggle("Day summary", "dayBrief", true,
                "3–4 sentences under the date, written by your AI from your intention, calendar, tasks and reading. "
                + (Ai.ready(this) ? "" : "Needs AI to be set up.")), 14);
        // Schedule: which calendars, and where they come from.
        ui.add(col, caption("Schedule"), 22);
        ui.add(col, toggle("Show Schedule", "showCalendar", true,
                "Today's events on Home. Only your AI sees them, for the day summary and Plan my day."), 6);
        if (!Cal.allowed(this)) {
            ui.add(col, valueRow("Calendar access", "Allow",
                    "Margin reads today's events on the tablet. Without it, Schedule stays empty.",
                    v -> Cal.ask(this)), 4);
        } else {
            List<Cal.Book> books = Cal.calendars(this);
            if (books.isEmpty()) {
                ui.add(col, valueRow("No calendar on this tablet yet", "How", "Add one, and its events appear here.",
                        v -> calendarHelp()), 4);
            }
            for (Cal.Book b : books) {
                boolean on = Cal.onHome(this, b.id);
                ui.add(col, valueRow(b.name, on ? "Shown" : "Hidden", b.account != null && !b.account.equals(b.name) ? b.account : null, v -> {
                    Cal.setOnHome(this, b.id, !on);
                    rebuild();
                }), 4);
            }
        }
        ui.add(col, toggle("Hide calendars shared with me", "calHideShared", false,
                "Leaves out calendars other people shared with you (a partner's, a team's). Your own stay."), 4);
        ui.add(col, valueRow("Where events come from", "Help",
                "Calendars Android syncs: Google, Outlook, iCloud. Not Boox's own Calendar app.", v -> calendarHelp()), 4);
        ui.add(col, valueRow("Calendar app", Apps.roleLabel(this, Apps.CALENDAR), "Opens when you tap an event or + Event.",
                v -> pickRole(Apps.CALENDAR)), 4);
        ui.add(col, caption("Daily goals"), 22);
        ui.add(col, caption("Reading, minutes a day"), 10);
        int[] rg = {15, 30, 45, 60, 90};
        col.addView(numberChips(rg, p.getInt("goalRead", 30), v -> { p.edit().putInt("goalRead", v).apply(); rebuild(); }), topMargin(6));
        ui.add(col, caption("Writing, minutes a day"), 14);
        int[] wg = {10, 15, 30, 45, 60};
        col.addView(numberChips(wg, p.getInt("goalWrite", 15), v -> { p.edit().putInt("goalWrite", v).apply(); rebuild(); }), topMargin(6));
        boolean usage = Usage.allowed(this);
        ui.add(col, valueRow("Count my reading and writing", usage ? "On" : "Off", v -> {
            try { startActivity(Usage.settingsIntent(this)); }
            catch (Exception e) { startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); }
        }), 14);
        ui.add(col, helpText("Uses Android's Usage access to add up time in reading apps (like NeoReader) and "
                + "writing apps (like Boox Notes). Without it, Home shows focus time only. Nothing leaves the tablet. "
                + "Long-press any app in Apps to say whether it counts as reading or writing."), 4);

        ui.add(col, caption("Focus"), 22);
        boolean dndOk = Focus.dndAllowed(this);
        ui.add(col, valueRow("Do Not Disturb during focus",
                p.getBoolean("focusDnd", false) && dndOk ? "On" : "Off", v -> {
                    if (!dndOk) {
                        p.edit().putBoolean("focusDnd", true).apply();
                        startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
                    } else {
                        p.edit().putBoolean("focusDnd", !p.getBoolean("focusDnd", false)).apply();
                        rebuild();
                    }
                }), 4);
        ui.add(col, toggle("Open Apps during focus without asking", "focusAppsOk", false, null), 8);


        // Reading: your books and the apps that open them.
        section(col, "reading", "Reading");
        ui.add(col, caption("Book folders"), 4);
        List<Uri> folders = Library.folders(this);
        if (folders.isEmpty()) ui.add(col, ui.body("No book folder chosen yet."), 6);
        for (Uri f : folders) {
            ui.add(col, valueRow(Library.folderName(f), "Remove", v -> {
                Library.forgetFolder(this, f);
                p.edit().putLong("libraryScanned", 0).apply();
                rebuild();
            }), 4);
        }
        ui.add(col, ui.button("Add a book folder", v -> {
            try { startActivityForResult(Library.pickFolderIntent(), REQ_FOLDER); }
            catch (Exception e) { Toast.makeText(this, "No folder picker on this device", Toast.LENGTH_LONG).show(); }
        }), 10);

        ui.add(col, caption("Book covers"), 22);
        ui.add(col, helpText("Margin takes each cover from inside the book (EPUB, PDF, CBZ). Books without one get a drawn paper cover."), 4);
        ui.add(col, toggle("Find missing covers online", "coversOnline", false,
                "Looks up books without a cover by title on Open Library (a free library by the Internet Archive). "
                + "Only titles are sent, never your files. Without it: those books keep a paper cover."), 10);
        TextView rc = ui.button("Refresh all covers", null);
        rc.setOnClickListener(v -> refreshCovers(rc));
        ui.add(col, rc, 8);

        ui.add(col, caption("Apps"), 22);
        for (String role : new String[]{Apps.READER, Apps.LIBRARY, Apps.DICT, Apps.BROWSER}) {
            ui.add(col, valueRow(Apps.roleName(role), Apps.roleLabel(this, role), v -> pickRole(role)), 4);
        }

        // Writing: pen, journal, notebook app, and where notes are copied.
        section(col, "writing", "Writing");
        ui.add(col, toggle("Write by hand on Home", "handInput", Ink.penPresent(),
                "Intention and tasks open a writing pad for the pen. Off: type them."), 14);
        ui.add(col, toggle("Journal with the pen", "journalPen", Ink.penPresent(),
                "Journal opens as pages to write on. Off: a typed page."), 14);
        String tpl = PenJournal.template(this);
        ui.add(col, valueRow("Journal template", PenJournal.name(tpl), v -> {
            String[] names = new String[PenJournal.TEMPLATES.length];
            for (int i = 0; i < names.length; i++) names[i] = PenJournal.name(PenJournal.TEMPLATES[i]);
            ui.dialog().setTitle("Journal template").setItems(names, (d, w) -> {
                p.edit().putString("journalTemplate", PenJournal.TEMPLATES[w]).apply();
                rebuild();
            }).show();
        }), 4);
        ui.add(col, helpText(PenJournal.about(tpl)), 0);
        ui.add(col, valueRow(Apps.roleName(Apps.NOTES), Apps.roleLabel(this, Apps.NOTES),
                "Notebook opens this app.", v -> pickRole(Apps.NOTES)), 14);
        if (Boox.isBoox(this)) {
            ui.add(col, valueRow("Find Boox screens", "Notes, Library…", v -> booxScreens()), 8);
            ui.add(col, helpText("Boox keeps Notes and Library inside its own home app. If Notebook or Library "
                    + "doesn't open the right screen, try the ones listed here and pick the one that works."), 2);
        }


        // Look.
        section(col, "look", "Look");
        ui.add(col, caption("Theme"), 4);
        ui.add(col, themes(), 8);
        ui.add(col, toggle("Dark pages", "ink", false, "White on black. Easier at night, and on some screens."), 8);
        ui.add(col, caption("Text size"), 14);
        float sc = p.getFloat("textScale", 1f);
        col.addView(chips(new String[]{"Normal", "Large", "Larger"}, sc > 1.25f ? 2 : sc > 1.05f ? 1 : 0,
                i -> { p.edit().putFloat("textScale", i == 2 ? 1.3f : i == 1 ? 1.15f : 1f).apply(); rebuild(); }), topMargin(6));
        if (!ui.clay && !ui.mono) {
            ui.add(col, caption("Accent"), 14);
            String[] acc = {"red", "blue", "green", "none"};
            String a = p.getString("accent", "red");
            int ai = 0;
            for (int i = 0; i < acc.length; i++) if (acc[i].equals(a)) ai = i;
            col.addView(chips(new String[]{"Red", "Blue", "Green", "Black"}, ai,
                    i -> { p.edit().putString("accent", acc[i]).apply(); rebuild(); }), topMargin(6));
        }
        ui.add(col, toggle("Colour app icons", "colorIcons", false, "Off keeps icons in calm greys."), 14);

        // Screen: how Margin sits on the tablet.
        section(col, "screen", "Screen");
        boolean isHome = isHome();
        ui.add(col, ui.body(isHome ? "Margin is your home screen." : "Margin isn't your home screen yet."), 6);
        if (!isHome) {
            ui.add(col, ui.solid("Make Margin my home screen", v -> askForHome()), 10);
            ui.add(col, helpText("If your tablet doesn't offer the choice, connect it to a computer and run:\n"
                    + "adb shell cmd package set-home-activity app.margin/.MainActivity"), 8);
        }
        ui.add(col, helpText("Boox may put apps it thinks are unused to sleep, which hides them from other "
                + "launchers. In the Boox app list, set the apps you use to never freeze."), 8);
        boolean side = p.getBoolean("navSide", true);
        ui.add(col, valueRow("Page tabs", side ? "Left side" : "Bottom",
                side ? "A slim bar on the left, so pages keep their full height." : "Along the bottom, like a phone.",
                v -> { p.edit().putBoolean("navSide", !side).apply(); rebuild(); }), 14);
        ui.add(col, toggle("Hide Android's bar", "hideNavBar", Ui.hideNavDefault(this),
                "The taskbar or Back, Home and Recents buttons along the bottom. Hidden: Margin gets the whole screen; "
                + "swipe up from the bottom edge to show the bar for a moment."), 14);
        ui.add(col, toggle("Hide Android's top bar", "hideTopBar", true,
                "Time, battery and Wi-Fi are on Home already, so pages start at the very top. "
                + "Swipe down from the top edge to see the bar for a moment."), 14);
        ui.add(col, toggle("Clean the screen when changing pages", "cleanOnPage", false,
                "A short black flash that clears e-ink ghosting. A two-finger tap does it any time."), 14);
        // Gestures: what fingers and the pen's button do.
        section(col, "gestures", "Gestures");
        ui.add(col, helpText("Fingers move around, the pen writes. Each gesture works on empty space; tap one to change it."), 4);
        if (Gestures.helperWanted(this) && !Gestures.helperOn(this)) {
            ui.add(col, valueRow("Screen lock", "Allow",
                    "A gesture is set to lock the screen. Android asks you once to allow it.",
                    v -> Gestures.openHelperSettings(this)), 10);
        }
        ui.add(col, caption("Fingers"), 14);
        for (String g : Gestures.ALL) {
            if (Gestures.PEN2.equals(g)) continue;
            ui.add(col, gestureRow(g), 4);
        }
        ui.add(col, caption("Pen"), 18);
        ui.add(col, gestureRow(Gestures.PEN2), 4);


        // Permissions: everything Margin can ask Android for, in one place.
        section(col, "permissions", "Permissions");
        ui.add(col, helpText("All optional. Each one says what it adds and what you miss without it. Tap to switch it on."), 4);
        boolean home = isHome();
        ui.add(col, valueRow("Home app", home ? "On" : "Off",
                "Margin opens when you press Home. Without it: open Margin like any other app.",
                v -> { if (!isHome()) askForHome(); else Gestures.openAppInfo(this); }), 10);
        ui.add(col, valueRow("Calendar", Cal.allowed(this) ? "On" : "Off",
                "Today's events in Schedule. Without it: Schedule stays empty.",
                v -> { if (!Cal.allowed(this)) Cal.ask(this); else Gestures.openAppInfo(this); }), 4);
        ui.add(col, valueRow("Usage access", Usage.allowed(this) ? "On" : "Off",
                "Minutes read and written today. Without it: Progress shows focus time only.", v -> {
                    try { startActivity(Usage.settingsIntent(this)); }
                    catch (Exception e) { startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); }
                }), 4);
        ui.add(col, valueRow("Do Not Disturb", Focus.dndAllowed(this) ? "On" : "Off",
                "Silence during a focus session. Without it: focus still works, notifications still arrive.",
                v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))), 4);
        boolean notes = android.os.Build.VERSION.SDK_INT < 33
                || checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        ui.add(col, valueRow("Notifications", notes ? "On" : "Off",
                "A quiet notice when a focus session ends. Without it: no notice.", v -> {
                    if (!notes && android.os.Build.VERSION.SDK_INT >= 33 && !p.getBoolean("notesAsked", false)) {
                        p.edit().putBoolean("notesAsked", true).apply();
                        requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 52);
                    } else {
                        startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
                    }
                }), 4);
        ui.add(col, valueRow("Screen lock", Gestures.helperOn(this) ? "On" : "Off",
                "Lets a double-tap lock the screen. Margin can do nothing else with it. After this kind of lock, "
                + "Android asks for your PIN once instead of fingerprint or face. Without it: lock with the power button.",
                v -> Gestures.openHelperSettings(this)), 4);
        ui.add(col, helpText("Remove Margin later? Switch Screen lock off first (tap it above), then uninstall."), 8);
        ui.add(col, valueRow("Install updates", getPackageManager().canRequestPackageInstalls() ? "On" : "Off",
                "Lets Margin install its own new versions from its GitHub page. Without it: download each new Margin.apk yourself.",
                v -> allowInstalls()), 4);

        // AI.
        aiSection(col);

        // Tasks from Google Tasks and Microsoft To Do (once this copy can sign in).
        if (TaskSync.available(this)) {
            section(col, "tasks", "Tasks");
            ui.add(col, helpText("Show tasks from Google Tasks and Microsoft To Do with Margin's own, in one list on Home. "
                    + "Off until you add an account. Tasks go straight between this tablet and Google or Microsoft."), 4);
            for (org.json.JSONObject ta : TaskSync.accounts(this)) ui.add(col, accountCard(ta), 14);
            LinearLayout adds = ui.row();
            adds.addView(ui.button("+ Google Tasks", v -> addAccount(TaskSync.GOOGLE)), ui.margins(Ui.weight(1), 0, 0, 6, 0));
            adds.addView(ui.button("+ Microsoft To Do", v -> addAccount(TaskSync.MICROSOFT)), ui.margins(Ui.weight(1), 6, 0, 0, 0));
            ui.add(col, adds, 14);
            ui.add(col, helpText("Add as many accounts as you like, even two from the same service."), 6);
            if (TaskSync.any(this)) {
                ui.add(col, valueRow("New tasks go to", TaskSync.targetName(this), v -> pickTaskTarget()), 12);
                ui.add(col, helpText("Typed tasks go there. Handwritten ones stay in Margin."), 0);
                TextView sn = ui.button("Sync now", null);
                sn.setOnClickListener(v -> {
                    say(sn, "Syncing…", true);
                    TaskSync.refresh(this, true, err -> runOnUiThread(() -> {
                        if (isFinishing()) return;
                        say(sn, err == null ? "Tasks are up to date ✓" : "Didn't sync · " + brief(err), false);
                    }));
                });
                ui.add(col, sn, 14);
            }
            ui.add(col, valueRow("Sign-in app IDs", TaskSync.ownId(this, TaskSync.GOOGLE) || TaskSync.ownId(this, TaskSync.MICROSOFT)
                    ? "Your own" : "Built in", v -> appIdDialog()), 10);
            ui.add(col, helpText("Optional: use your own Google or Microsoft app ID instead of Margin's."), 0);
        }

        // Sync notes to the user's own cloud.
        section(col, "sync", "Sync notes");
        ui.add(col, helpText("Every time you save, Margin copies the note to places you own. Nothing goes through Margin."), 4);
        String fname = Sync.folderName(this);
        ui.add(col, valueRow("Folder", fname == null ? "Off" : fname, v -> {
            if (fname == null) {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), Sync.REQ_FOLDER);
            } else {
                ui.dialog().setTitle("Notes are copied to " + fname)
                        .setPositiveButton("Choose another", (d, w) -> startActivityForResult(
                                new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), Sync.REQ_FOLDER))
                        .setNeutralButton("Stop", (d, w) -> { Sync.setFolder(this, null); rebuild(); })
                        .setNegativeButton("Close", null).show();
            }
        }), 8);
        ui.add(col, helpText("Each note as a Markdown file. Pick a folder your cloud app syncs (Boox Cloud, Dropbox, Drive, Syncthing…)."), 0);
        String nt = p.getString("notionTitle", null);
        ui.add(col, valueRow("Notion", Sync.notionOn(this) ? (nt != null ? nt : "On") : "Off", v -> notionDialog()), 8);
        ui.add(col, helpText("Each note becomes a page inside a Notion page you choose."), 0);
        ui.add(col, valueRow("Google Keep", "Send from a note", v -> ui.dialog().setTitle("Google Keep")
                .setMessage("Google doesn't let apps sync with personal Keep accounts. In a note, tap More → Send to Keep or another app.")
                .setPositiveButton("OK", null).show()), 8);
        if (Sync.any(this)) {
            TextView cn = ui.button("Copy all notes now", null);
            cn.setOnClickListener(v -> {
                say(cn, "Copying…", true);
                new Thread(() -> {
                    String msg = Sync.all(this);
                    runOnUiThread(() -> { if (!isFinishing()) say(cn, brief(msg) + " ✓", false); });
                }).start();
            });
            ui.add(col, cn, 12);
        }

        // Backup.
        section(col, "backup", "Your data");
        ui.add(col, helpText("Everything stays on this tablet. Keep a copy wherever you like."), 4);
        LinearLayout r = ui.row();
        r.addView(ui.button("Export notes", v -> startActivityForResult(
                Backup.createIntent("Margin notes.md", "text/markdown"), Backup.REQ_NOTES)), ui.margins(Ui.weight(1), 0, 0, 6, 0));
        r.addView(ui.button("Back up all", v -> startActivityForResult(
                Backup.createIntent("Margin backup " + Store.dayKey(System.currentTimeMillis()) + ".json",
                        "application/json"), Backup.REQ_EXPORT)), ui.margins(Ui.weight(1), 6, 0, 6, 0));
        r.addView(ui.button("Restore", v -> startActivityForResult(Backup.openIntent(), Backup.REQ_IMPORT)),
                ui.margins(Ui.weight(1), 6, 0, 0, 0));
        ui.add(col, r, 10);
        ui.add(col, helpText("Backups never include your AI keys. Restoring adds notes and tasks to the ones you have."), 8);

        // About.
        section(col, "about", "About");
        ui.add(col, ui.body("Margin " + BuildConfig.VERSION_NAME + ". A quiet launcher for e-ink tablets: read more, "
                + "write more, stay focused and organised."), 6);
        ui.add(col, helpText("No accounts, no ads, no tracking. Notes, tasks and settings live only on this "
                + "tablet. The only data that leaves it is what you send to the AI provider you set up, "
                + "directly and encrypted. Free and open source (MIT)."), 8);
        ui.add(col, caption("Updates"), 18);
        String ready = Updater.ready(this);
        long checked = Updater.lastCheck(this);
        ui.add(col, ui.body(!ready.isEmpty() ? "Margin " + ready + " is ready. You have " + BuildConfig.VERSION_NAME + "."
                : "You have Margin " + BuildConfig.VERSION_NAME + "." + (checked > 0
                ? " Up to date when checked " + (System.currentTimeMillis() - checked < 60_000 ? "just now"
                : android.text.format.DateUtils.getRelativeTimeSpanString(checked).toString().toLowerCase(java.util.Locale.ROOT)) + "." : "")), 6);
        TextView ub = ready.isEmpty() ? ui.button("Check for updates", null) : ui.solid("Update to " + ready + "  ›", null);
        ub.setOnClickListener(v -> checkUpdates(ub, !ready.isEmpty()));
        ui.add(col, ub, 8);
        String um = Updater.mode(this);
        ui.add(col, valueRow("Automatic updates", Updater.AUTO.equals(um) ? "Install by itself" : Updater.TELL.equals(um) ? "Tell me" : "Off",
                "Margin asks its GitHub page for a newer version twice a day. Off: nothing is checked; tap Check for updates now and then.",
                v -> pickUpdateMode()), 10);
        if (!getPackageManager().canRequestPackageInstalls()) {
            ui.add(col, valueRow("Allow Margin to install updates", "Allow",
                    "Android asks once. Without it: download each new Margin.apk yourself.", v -> allowInstalls()), 4);
        }

        ui.add(col, valueRow("Show the tour again", "8 pages", "What's where in Margin, with the first steps.",
                v -> TourActivity.open(this)), 10);
        ui.add(col, ui.link("github.com/intensivefootcream/margin", v -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/intensivefootcream/margin"))); }
            catch (Exception ignored) {}
        }), 4);

        // Show only the chosen group, under its own title.
        String key = null;
        for (int i = 0; i < col.getChildCount(); ) {
            View ch = col.getChildAt(i);
            if (ch == bar) { i++; continue; }
            for (Map.Entry<String, View> e : sections.entrySet()) if (e.getValue() == ch) key = e.getKey();
            if (!jumpTo.equals(key) || ch == sections.get(jumpTo)) col.removeViewAt(i);
            else i++;
        }
        String name = names.get(jumpTo);
        if (name != null) pageTitle.setText(name);
        col.addView(ui.space(8), 1);
        tidy(col);
        setContentView(ui.page(sv, 680));
    }

    /** The list of groups: each one a row with an icon, a name and what it holds. */
    private void index(LinearLayout col) {
        String ai = Ai.ready(this) ? Ai.name(Ai.provider(this)) : "Not set up";
        String sync = Sync.notionOn(this) && Sync.folder(this) != null ? "Notion and a folder"
                : Sync.notionOn(this) ? "Notion" : Sync.folder(this) != null ? "Folder: " + Sync.folderName(this) : "Off";
        String look = (ui.clay ? "Clay" : ui.mono ? "Monochrome" : "Paper · " + accentName())
                + (p.getBoolean("ink", false) ? " · dark" : "");
        Object[] tasksRow = {"tasks", "Tasks", R.drawable.ic_tasks, taskSub()};
        String who = p.getString("userName", "").trim();
        String today = (who.isEmpty() ? "" : who + " · ") + "Read " + p.getInt("goalRead", 30) + " · Write " + p.getInt("goalWrite", 15) + " min a day";
        Object[] todayRow = {"today", "Today", R.drawable.ic_home_cfg, today};
        Object[] readRow = {"reading", "Reading", R.drawable.ic_nav_read, Library.folders(this).isEmpty() ? "No book folder yet · " + Apps.roleShort(this, Apps.READER)
                : Library.folders(this).size() + " book folder" + (Library.folders(this).size() == 1 ? "" : "s") + " · " + Apps.roleShort(this, Apps.READER)};
        Object[] writeRow = {"writing", "Writing", R.drawable.ic_nav_write, (Ink.penPresent() ? "Pen, journal" : "Journal") + " · " + PenJournal.name(PenJournal.template(this))};
        Object[] syncRow = {"sync", "Sync notes", R.drawable.ic_cloud, sync};
        Object[][][] groups = {
                TaskSync.available(this)
                        ? new Object[][]{todayRow, tasksRow, readRow, writeRow, syncRow}
                        : new Object[][]{todayRow, readRow, writeRow, syncRow},
                {{"look", "Look", R.drawable.ic_palette, look},
                 {"screen", "Screen", R.drawable.ic_screen, (sideNav() ? "Tabs on the side" : "Tabs at the bottom")
                         + (p.getBoolean("hideNavBar", Ui.hideNavDefault(this)) ? " · full screen" : "")},
                 {"gestures", "Gestures", R.drawable.ic_gesture, "Double-tap: "
                         + Gestures.label(this, Gestures.action(this, Gestures.TAP2)).toLowerCase(java.util.Locale.ROOT)
                         + " · pen button: " + Gestures.label(this, Gestures.action(this, Gestures.PEN2)).toLowerCase(java.util.Locale.ROOT)}},
                {{"ai", "AI", R.drawable.ic_nav_ask, ai},
                 {"permissions", "Permissions", R.drawable.ic_shield, permSub()}},
                {{"backup", "Your data", R.drawable.ic_box, "Export, back up, restore"},
                 {"about", "About", R.drawable.ic_info, "Margin " + BuildConfig.VERSION_NAME
                         + (Updater.ready(this).isEmpty() ? "" : " · " + Updater.ready(this) + " ready")}},
        };
        for (Object[][] g : groups) {
            LinearLayout card = ui.col();
            card.setBackground(ui.box(ui.line, 1f, ui.card, 14));
            card.setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4));
            for (int i = 0; i < g.length; i++) {
                Object[] it = g[i];
                if (i > 0) {
                    View line = new View(this);
                    line.setBackgroundColor(ui.soft);
                    card.addView(line, ui.margins(new LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            Math.max(1, ui.dp(1))), 58, 0, 12, 0));
                }
                card.addView(indexRow((String) it[0], (String) it[1], (Integer) it[2], (String) it[3]), Ui.fill());
            }
            ui.add(col, card, 22);
        }
    }

    private String permSub() {
        boolean notes = android.os.Build.VERSION.SDK_INT < 33
                || checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        boolean[] on = {isHome(), Cal.allowed(this), Usage.allowed(this), Focus.dndAllowed(this), notes, Gestures.helperOn(this),
                getPackageManager().canRequestPackageInstalls()};
        int n = 0;
        for (boolean b : on) if (b) n++;
        return n + " of " + on.length + " on";
    }

    private String taskSub() {
        List<org.json.JSONObject> acc = TaskSync.accounts(this);
        if (acc.isEmpty()) return "Google Tasks, Microsoft To Do";
        if (acc.size() == 1) return TaskSync.name(acc.get(0).optString("provider")) + " · " + acc.get(0).optString("email");
        return acc.size() + " accounts";
    }

    private View indexRow(String key, String name, int icon, String sub) {
        LinearLayout r = ui.row();
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(ui.dp(64));
        r.setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10));
        r.addView(ui.icon(icon, 24, ui.fg));
        LinearLayout t = ui.col();
        t.setPadding(ui.dp(18), 0, 0, 0);
        t.addView(ui.text(name, 18, ui.serif, ui.fg));
        TextView m = ui.meta(sub);
        m.setSingleLine(true);
        m.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.addView(m);
        r.addView(t, Ui.weight(1));
        r.addView(ui.text("›", 22, ui.sans, ui.muted), Ui.wrap());
        ui.press(r);
        r.setOnClickListener(v -> open(this, key));
        return r;
    }

    private String accentName() {
        String a = p.getString("accent", "red");
        return "none".equals(a) ? "black accent" : a + " accent";
    }

    // ---- AI -----------------------------------------------------------------

    private void aiSection(LinearLayout col) {
        section(col, "ai", "AI");
        ui.add(col, helpText("Bring your own key. Margin talks to the provider directly; there is no Margin "
                + "server. You pay the provider for what you use (usually cents a day)."), 4);
        ui.add(col, toggle("Read my handwriting", "aiHandwriting", true,
                "Handwritten tasks, intentions and journal pages are sent to your AI as pictures and come back as text, "
                + "so the summary, Plan my day and search can use them."), 10);
        ui.add(col, caption("Choose a provider"), 14);
        ui.add(col, providerTable(), 8);
        String pv = aiProvider;
        ui.add(col, caption("Set up " + Ai.name(pv) + ":  ① Get a key   ② Paste it   ③ Test"), 18);

        if (Ai.CUSTOM.equals(pv)) {
            ui.add(col, helpText("Any server that speaks the OpenAI chat format: Ollama, LM Studio, llama.cpp, "
                    + "Mistral, Groq and others. On your home network, http:// works; anywhere else, use https://."), 4);
            EditText url = ui.field("http://192.168.1.20:11434/v1", false);
            url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            url.setText(p.getString("aiBaseUrl", ""));
            ui.add(col, url, 8);
            ui.add(col, ui.button("Save address", v -> {
                p.edit().putString("aiBaseUrl", url.getText().toString().trim()).apply();
                Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
                rebuild();
            }), 8);
        }

        boolean hasKey = !Ai.key(this, pv).isEmpty();
        if (hasKey) {
            String k = Ai.key(this, pv);
            ui.add(col, valueRow("API key", "•••• " + k.substring(Math.max(0, k.length() - 4)), v ->
                    ui.dialog().setTitle("API key")
                            .setItems(new String[]{"Replace key", "Remove key"}, (d, w) -> {
                                if (w == 0) { Secret.put(this, "key_" + pv, ""); rebuild(); }
                                else { Secret.put(this, "key_" + pv, ""); rebuild(); }
                            }).show()), 8);
        } else {
            EditText key = ui.field(Ai.CUSTOM.equals(pv) ? "API key (if your server needs one)" : "Paste your API key", false);
            key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            key.setTypeface(ui.sans);
            ui.add(col, key, 8);
            LinearLayout kr = ui.row();
            kr.addView(ui.solid("Save key", v -> {
                String s = key.getText().toString().trim();
                if (s.isEmpty()) return;
                Secret.put(this, "key_" + pv, s);
                if (Ai.key(this, pv).isEmpty()) {
                    Toast.makeText(this, "Couldn't store the key securely on this device", Toast.LENGTH_LONG).show();
                } else Toast.makeText(this, "Key saved, encrypted", Toast.LENGTH_SHORT).show();
                rebuild();
            }), ui.margins(Ui.weight(1), 0, 0, 6, 0));
            String getUrl = Ai.keyUrl(pv);
            if (!getUrl.isEmpty()) {
                kr.addView(ui.button("Get a key", v -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(getUrl))); }
                    catch (Exception e) { Toast.makeText(this, getUrl, Toast.LENGTH_LONG).show(); }
                }), ui.margins(Ui.weight(1), 6, 0, 0, 0));
            }
            ui.add(col, kr, 8);
        }

        String model = Ai.model(this, pv);
        ui.add(col, valueRow("Model", model + "  ▾", v -> pickModel(pv)), 10);
        LinearLayout tr = ui.row();
        TextView test = ui.button("Test " + Ai.name(pv), null);
        test.setOnClickListener(v -> testAi(test, pv));
        tr.addView(test, Ui.weight(1));
        ui.add(col, tr, 8);
        ui.add(col, helpText("Your key is encrypted with this tablet's hardware keystore and is never included "
                + "in backups. What you ask, and the notes or tasks an action names, are sent to "
                + Ai.name(pv) + " under its own privacy terms."), 10);
        ui.add(col, helpText("Tip: select text in any app (NeoReader, the browser) and choose “Ask Margin”."), 8);
    }

    /** Which AI is which: cost and what it's good at, side by side. Tap a row to choose it. */
    private View providerTable() {
        // {provider, name, cost, good for, recommended}
        String[][] rows = {
                {Ai.GEMINI, "Gemini", "Free to start", "Daily summary, handwriting, everyday help. Free use has daily limits, and Google may use free chats to improve its products.", "1"},
                {Ai.CLAUDE, "Claude", "Pay per use", "The best help with reading and writing: reflections, tidying notes, weekly reviews.", ""},
                {Ai.OPENAI, "ChatGPT", "Pay per use", "Good all-round help.", ""},
                {Ai.OPENROUTER, "OpenRouter", "Some models free", "One key for many AIs, including free ones.", ""},
                {Ai.CUSTOM, "Your computer", "Free", "Fully private: runs on your own computer (Ollama, LM Studio).", ""}};
        LinearLayout card = ui.col();
        card.setBackground(ui.box(ui.line, 1f, ui.card, 14));
        // Header.
        LinearLayout h = ui.row();
        h.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(8));
        h.addView(ui.label("AI"), Ui.weight(1.1f));
        h.addView(ui.label("Cost"), Ui.weight(1f));
        h.addView(ui.label("Good for"), Ui.weight(2.2f));
        card.addView(h, Ui.fill());
        for (String[] r : rows) {
            View line = new View(this);
            line.setBackgroundColor(ui.mono ? ui.fg : ui.soft);
            card.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ui.dp(1))));
            boolean on = r[0].equals(aiProvider);
            LinearLayout row = ui.row();
            row.setGravity(Gravity.TOP);
            row.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
            LinearLayout nameCol = ui.col();
            nameCol.addView(ui.text((on ? "● " : "○ ") + r[1], 16.5f, on ? ui.sansBold : ui.sans, ui.fg));
            if (!r[4].isEmpty()) {
                TextView badge = ui.text("Recommended", 11.5f, ui.sansBold, ui.clay ? ui.onAccent : ui.bg);
                badge.setPadding(ui.dp(8), ui.dp(2), ui.dp(8), ui.dp(3));
                badge.setBackground(ui.box(0, 0, ui.clay ? ui.accent : ui.fg, 10));
                nameCol.addView(badge, ui.margins(Ui.wrap(), 0, 6, 0, 0));
            }
            row.addView(nameCol, Ui.weight(1.1f));
            row.addView(ui.text(r[2], 14.5f, ui.sans, ui.fg), Ui.weight(1f));
            TextView good = ui.meta(r[3]);
            good.setLineSpacing(0, 1.15f);
            row.addView(good, Ui.weight(2.2f));
            ui.press(row, null);
            row.setOnClickListener(v -> {
                aiProvider = r[0];
                p.edit().putString("aiProvider", aiProvider).apply();
                rebuild();
            });
            card.addView(row, Ui.fill());
        }
        return card;
    }

    /** Good choices for each provider, with a word on each. Works without a key or a connection. */
    private static String[][] suggestedModels(String pv) {
        switch (pv) {
            case Ai.CLAUDE: return new String[][]{{"claude-opus-5-5", "best for reading and writing"},
                    {"claude-sonnet-5-5", "faster, costs less"}, {"claude-haiku-5-5", "quickest, cheapest"}};
            case Ai.GEMINI: return new String[][]{{"gemini-flash-latest", "free, smart (default)"},
                    {"gemini-flash-lite-latest", "free, quickest"}, {"gemini-pro-latest", "best, smaller free allowance"}};
            default: return new String[][]{{Ai.defaultModel(pv), "Margin's default"}};
        }
    }

    /** The model menu: suggested models, every model the provider offers, or a name you type. */
    private void pickModel(String pv) {
        String[][] sug = suggestedModels(pv);
        String cur = Ai.model(this, pv);
        List<String> keys = new ArrayList<>();
        List<CharSequence> labels = new ArrayList<>();
        for (String[] m : sug) {
            keys.add(m[0]);
            labels.add((m[0].equals(cur) ? "● " : "○ ") + m[0] + "  ·  " + m[1]);
        }
        boolean known = false;
        for (String k : keys) if (k.equals(cur)) known = true;
        if (!known) { keys.add(0, cur); labels.add(0, "● " + cur + "  ·  your choice"); }
        keys.add("*all"); labels.add("All models from " + Ai.name(pv) + "…");
        keys.add("*type"); labels.add("Type a model name…");
        ui.dialog().setTitle("Model").setItems(labels.toArray(new CharSequence[0]), (d, w) -> {
            String k = keys.get(w);
            if ("*all".equals(k)) loadModels(pv);
            else if ("*type".equals(k)) editModel(pv);
            else { p.edit().putString("aiModel_" + pv, k).apply(); rebuild(); }
        }).setNegativeButton("Cancel", null).show();
    }

    private void editModel(String pv) {
        EditText e = ui.field(Ai.defaultModel(pv), false);
        e.setTypeface(ui.sans);
        e.setText(Ai.model(this, pv));
        LinearLayout f = ui.col();
        f.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(18));
        f.addView(e);
        ui.dialog().setTitle("Model name").setView(f)
                .setPositiveButton("Save", (d, w) -> {
                    p.edit().putString("aiModel_" + pv, e.getText().toString().trim()).apply();
                    rebuild();
                })
                .setNeutralButton("Default", (d, w) -> { p.edit().remove("aiModel_" + pv).apply(); rebuild(); })
                .setNegativeButton("Cancel", null).show();
    }

    private void loadModels(String pv) {
        Toast.makeText(this, "Asking " + Ai.name(pv) + " for its models…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            List<String> list = null;
            String err = null;
            if (Ai.key(this, pv).isEmpty() && !Ai.CUSTOM.equals(pv) && !Ai.OPENROUTER.equals(pv)) err = "Save your " + Ai.name(pv) + " key first, then the full list can load.";
            else try { list = Ai.models(this, pv); }
            catch (Ai.AiException e) { err = e.getMessage(); }
            catch (Throwable e) { err = "Couldn't read the list. Pick a suggested model or type a name."; }
            final List<String> fl = list;
            final String fe = err;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (fe != null || fl == null || fl.isEmpty()) {
                    ui.dialog().setTitle("Couldn't load models")
                            .setMessage(fe != null ? fe : "The provider returned no models.")
                            .setPositiveButton("OK", null).show();
                    return;
                }
                String[] items = fl.toArray(new String[0]);
                ui.dialog().setTitle("Choose a model").setItems(items, (d, w) -> {
                    p.edit().putString("aiModel_" + pv, items[w]).apply();
                    rebuild();
                }).setNegativeButton("Cancel", null).show();
            });
        }, "margin-models").start();
    }

    // ---- helpers ------------------------------------------------------------

    // ---- themes -------------------------------------------------------------------

    /** Three small pages side by side, each drawn in its own theme. Tap one to use it. */
    private View themes() {
        String[][] ts = {{"paper", "Paper", "Black ink on white, one red accent. The default.", "Noto Serif · Roboto"},
                {"clay", "Clay", "White paper, warm lines, deep coral.", "Source Serif 4 · Inter"},
                {"mono", "Monochrome", "Pure black and white, bolder lines. Sharpest on black-and-white e-ink.", "Noto Serif · Roboto Medium"}};
        LinearLayout r = ui.row();
        r.setGravity(Gravity.TOP);
        String cur = ui.theme;
        for (int i = 0; i < ts.length; i++) {
            String key = ts[i][0];
            boolean on = key.equals(cur);
            Ui t = new Ui(this, key); // the theme's own colours, for its preview
            LinearLayout c = ui.col();
            c.setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(12));
            c.setBackground(ui.box(on ? ui.fg : ui.line, on ? 2.5f : 1f, ui.bg, 14));
            // The preview: a tiny page.
            LinearLayout pv = new LinearLayout(this);
            pv.setOrientation(LinearLayout.VERTICAL);
            pv.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(12));
            pv.setBackground(t.box(t.line, 1f, t.bg, 8));
            TextView aa = t.text("Aa", 26, t.serif, t.fg);
            pv.addView(aa, Ui.wrap());
            View bar = new View(this);
            bar.setBackground(t.box(0, 0, t.accent, 2));
            pv.addView(bar, ui.margins(new LinearLayout.LayoutParams(ui.dp(34), ui.dp(4)), 0, 6, 0, 0));
            View l1 = new View(this);
            l1.setBackgroundColor(t.muted);
            pv.addView(l1, ui.margins(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ui.dp(t.mono ? 2 : 1))), 0, 10, 0, 0));
            View l2 = new View(this);
            l2.setBackgroundColor(t.muted);
            pv.addView(l2, ui.margins(new LinearLayout.LayoutParams(ui.dp(50), Math.max(1, ui.dp(t.mono ? 2 : 1))), 0, 7, 0, 0));
            TextView btn = t.text("Save", 11, t.sansBold, t.clay ? t.onAccent : t.fg);
            btn.setGravity(Gravity.CENTER);
            btn.setPadding(ui.dp(10), ui.dp(3), ui.dp(10), ui.dp(3));
            btn.setBackground(t.clay ? t.box(0, 0, t.accent, 5) : t.box(t.fg, 1.5f, t.bg, 5));
            pv.addView(btn, ui.margins(Ui.wrap(), 0, 10, 0, 0));
            c.addView(pv, Ui.fill());
            TextView name = ui.text(ts[i][1], 16.5f, on ? ui.sansBold : ui.sans, ui.fg);
            c.addView(name, ui.margins(Ui.wrap(), 2, 10, 0, 0));
            TextView about = ui.meta(ts[i][2]);
            about.setLineSpacing(0, 1.1f);
            c.addView(about, ui.margins(Ui.fill(), 2, 3, 0, 0));
            TextView fonts = t.text("Fonts: " + ts[i][3], 12.5f, t.sans, ui.muted);
            c.addView(fonts, ui.margins(Ui.fill(), 2, 6, 0, 0));
            c.setClickable(true);
            c.setOnClickListener(v -> {
                p.edit().putString("theme", key).apply();
                rebuild();
            });
            r.addView(c, ui.margins(Ui.weight(1), i == 0 ? 0 : 6, 0, i == ts.length - 1 ? 0 : 6, 0));
        }
        return r;
    }

    // ---- task accounts ----------------------------------------------------------

    private View accountCard(org.json.JSONObject a) {
        LinearLayout card = ui.col();
        card.setBackground(ui.box(ui.line, 1f, ui.card, 14));
        card.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        String id = a.optString("id");
        LinearLayout head = ui.row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout t = ui.col();
        t.addView(ui.text(TaskSync.name(a.optString("provider")), 18, ui.serif, ui.fg));
        t.addView(ui.meta(a.optString("email")));
        head.addView(t, Ui.weight(1));
        head.addView(ui.link("Remove", v -> ui.dialog().setTitle("Remove " + a.optString("email") + "?")
                .setMessage("Its tasks disappear from Margin. Nothing changes at " + TaskSync.name(a.optString("provider")) + ".")
                .setPositiveButton("Remove", (d, w) -> { TaskSync.remove(this, id); rebuild(); })
                .setNegativeButton("Keep", null).show()), Ui.wrap());
        card.addView(head, Ui.fill());
        if (a.optBoolean("needsSignIn")) {
            card.addView(helpText("Signed out. Sign in again to keep these tasks up to date."), topMargin(8));
            card.addView(ui.solid("Sign in again", v -> TaskSync.signIn(this, a.optString("provider"))), topMargin(8));
        }
        org.json.JSONArray lists = a.optJSONArray("lists");
        if (lists != null) for (int i = 0; i < lists.length(); i++) {
            org.json.JSONObject l = lists.optJSONObject(i);
            if (l == null) continue;
            boolean on = l.optBoolean("on", true);
            String lid = l.optString("id");
            card.addView(valueRow(l.optString("title"), on ? "Shown" : "Hidden", v -> {
                TaskSync.setListOn(this, id, lid, !on);
                TaskSync.refresh(this, true, err -> runOnUiThread(this::rebuild));
                rebuild();
            }), topMargin(4));
        }
        return card;
    }

    private void addAccount(String provider) {
        if (TaskSync.clientId(this, provider).isEmpty()) {
            ui.dialog().setTitle(TaskSync.name(provider))
                    .setMessage("Sign-in for " + TaskSync.name(provider) + " isn't switched on in this copy of Margin yet. "
                            + "If you have your own app ID, add it under Sign-in app IDs.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        TaskSync.signIn(this, provider);
    }

    private void pickTaskTarget() {
        List<String> names = new java.util.ArrayList<>(), keys = new java.util.ArrayList<>();
        names.add("Margin (on this tablet)");
        keys.add("");
        for (org.json.JSONObject a : TaskSync.accounts(this)) {
            org.json.JSONArray ls = a.optJSONArray("lists");
            if (ls == null) continue;
            for (int i = 0; i < ls.length(); i++) {
                org.json.JSONObject l = ls.optJSONObject(i);
                if (l == null) continue;
                names.add(l.optString("title") + " · " + a.optString("email"));
                keys.add(a.optString("id") + "|" + l.optString("id"));
            }
        }
        ui.dialog().setTitle("New tasks go to").setItems(names.toArray(new String[0]), (d, w) -> {
            p.edit().putString("taskTarget", keys.get(w)).apply();
            rebuild();
        }).show();
    }

    private void appIdDialog() {
        LinearLayout box = ui.col();
        box.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(18));
        box.addView(ui.meta("Margin signs in with app IDs registered by its developer. If you'd rather use your own, "
                + "paste it here. Leave empty to use Margin's.\n\nGoogle: an Android OAuth client for app.margin, with custom URI scheme on. "
                + "Microsoft: a public client app with the redirect app.margin://auth."));
        EditText g = ui.field("Google client ID", false);
        g.setText(p.getString("clientId_" + TaskSync.GOOGLE, ""));
        EditText m = ui.field("Microsoft application (client) ID", false);
        m.setText(p.getString("clientId_" + TaskSync.MICROSOFT, ""));
        box.addView(g, topMargin(12));
        box.addView(m, topMargin(8));
        ui.dialog().setTitle("Sign-in app IDs").setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    p.edit().putString("clientId_" + TaskSync.GOOGLE, g.getText().toString().trim())
                            .putString("clientId_" + TaskSync.MICROSOFT, m.getText().toString().trim()).apply();
                    rebuild();
                })
                .setNegativeButton("Cancel", null).show();
    }

    // ---- updates ------------------------------------------------------------

    private void allowInstalls() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            Gestures.openAppInfo(this);
        }
    }

    private void pickUpdateMode() {
        String[] keys = {Updater.OFF, Updater.TELL, Updater.AUTO};
        String[] labels = {"Off", "Tell me when there's a new version", "Install by itself while the screen is off"};
        int cur = Arrays.asList(keys).indexOf(Updater.mode(this));
        ui.dialog().setTitle("Automatic updates").setSingleChoiceItems(labels, Math.max(0, cur), (d, w) -> {
            Updater.setMode(this, keys[w]);
            d.dismiss();
            if (!Updater.OFF.equals(keys[w]) && !getPackageManager().canRequestPackageInstalls()) allowInstalls();
            rebuild();
        }).setNegativeButton("Cancel", null).show();
    }

    /** Says what a button is doing inside the button itself, instead of a pop-up. */
    private static void say(TextView b, String s, boolean busy) {
        b.setText(s);
        b.setEnabled(!busy);
        b.setClickable(!busy);
        b.setAlpha(busy ? 0.6f : 1f);
    }

    /** First sentence of a message, short enough to sit inside a button. */
    private static String brief(String s) {
        if (s == null || s.trim().isEmpty()) return "something went wrong";
        String t = s.trim().replace('\n', ' ');
        String low = t.toLowerCase(java.util.Locale.ROOT);
        if (low.contains("failed to connect") || low.contains("unable to resolve") || low.contains("timed out")
                || low.contains("timeout") || low.contains("network is unreachable")) return "no internet connection";
        int dot = t.indexOf(". ");
        if (dot > 0 && dot < 90) t = t.substring(0, dot);
        if (t.endsWith(".")) t = t.substring(0, t.length() - 1);
        return t.length() > 90 ? t.substring(0, 88) + "…" : t;
    }

    /** One tiny request to the chosen AI; the answer (or why not) shows in the Test button. */
    private void testAi(TextView b, String pv) {
        if (!pv.equals(Ai.provider(this))) p.edit().putString("aiProvider", pv).apply();
        if (!Ai.ready(this)) { say(b, "Save your key first, then test", false); return; }
        say(b, "Testing " + Ai.name(pv) + "…", true);
        final String system = Ai.SYSTEM;
        List<String[]> m = new java.util.ArrayList<>();
        m.add(new String[]{"user", "Reply with the single word: connected"});
        new Thread(() -> {
            String err = null;
            try {
                if (Ai.clean(Ai.complete(this, system, m)).isEmpty()) err = "the model sent an empty answer";
            } catch (Ai.AiException e) { err = e.getMessage(); }
            catch (Throwable e) { err = "no answer"; }
            final String fe = err;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                say(b, fe == null ? "Connected ✓  " + Ai.model(this, pv) : "Didn't connect · " + brief(fe), false);
            });
        }, "margin-test").start();
    }

    /** Asks GitHub for the newest Margin. The button itself says what it found; a second tap updates. */
    private void checkUpdates(TextView b, boolean thenInstall) {
        if (b.getTag() instanceof Updater.Release) { updateNow(b, (Updater.Release) b.getTag()); return; }
        say(b, "Checking…", true);
        Updater.check(this, (r, err) -> {
            if (isFinishing()) return;
            if (err != null) { say(b, "Couldn't check · " + brief(err) + " · Try again", false); return; }
            if (!Updater.newer(r.version, BuildConfig.VERSION_NAME) || r.apk.isEmpty()) {
                say(b, "Up to date ✓  Margin " + BuildConfig.VERSION_NAME, false);
                return;
            }
            b.setTag(r);
            if (thenInstall) { updateNow(b, r); return; }
            say(b, "Update to " + r.version + "  ›", false);
        });
    }

    private void updateNow(TextView b, Updater.Release r) {
        if (!getPackageManager().canRequestPackageInstalls()) {
            // Android asks once; the button says so and takes you there.
            say(b, "Allow installs first  ›", false);
            b.setOnClickListener(v -> {
                allowInstalls();
                say(b, "Update to " + r.version + "  ›", false);
                b.setOnClickListener(w -> updateNow(b, r));
            });
            return;
        }
        say(b, "Starting…", true);
        Updater.interactive = true;
        new Thread(() -> Updater.install(this, r, (msg, failed) -> runOnUiThread(() -> {
            if (isFinishing()) return;
            if (failed) say(b, "Didn't finish · " + brief(msg) + " · Try again", false);
            else say(b, msg.startsWith("Installing") ? "Installing… Margin reopens by itself" : msg, true);
        })), "margin-update").start();
    }

    /** Reads every cover again; the button counts them as it goes and says how many it found. */
    private void refreshCovers(TextView b) {
        List<org.json.JSONObject> books = Library.cached(this);
        if (books.isEmpty()) { say(b, "No books yet · add a folder first", false); return; }
        say(b, "Reading " + books.size() + " covers…", true);
        Covers.refresh(this, books, (found, total) -> {
            if (isFinishing()) return;
            say(b, found + " of " + total + " books have a cover ✓", false);
        });
    }

    /** Group names from before 2.0, still used by older links. */
    private boolean sideNav() { return p.getBoolean("navSide", true); }

    private static String legacy(String k) {
        if (k == null) return null;
        switch (k) {
            case "home": return "screen";
            case "apps": case "books": return "reading";
            case "goals": case "focus": return "today";
            default: return k;
        }
    }

    /** Where Schedule's events come from, and how to get a calendar onto the tablet. */
    private void calendarHelp() {
        ui.dialog().setTitle("Getting your calendar here")
                .setMessage("Margin shows calendars that Android syncs on this tablet.\n\n"
                        + "Google Calendar: Android Settings → Accounts → Add account → Google, then switch Calendar sync on.\n\n"
                        + "Outlook: install Outlook, sign in, then Outlook settings → your account → Sync calendars.\n\n"
                        + "iCloud or another CalDAV calendar: the free app DAVx5.\n\n"
                        + "Boox's own Calendar is a notebook: what you write there stays inside it, so Margin can't show it.")
                .setPositiveButton("Open Accounts", (d, w) -> {
                    try { startActivity(new Intent(Settings.ACTION_SYNC_SETTINGS)); }
                    catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
                })
                .setNegativeButton("Close", null).show();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        rebuild();
    }

    private void nameDialog() {
        android.widget.EditText f = ui.field("Your name", false);
        f.setText(p.getString("userName", ""));
        f.setSingleLine(true);
        LinearLayout box = ui.col();
        box.setPadding(ui.dp(22), ui.dp(8), ui.dp(22), 0);
        box.addView(f, Ui.fill());
        ui.dialog().setTitle("What should Margin call you?").setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    p.edit().putString("userName", f.getText().toString().trim()).apply();
                    rebuild();
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void section(LinearLayout col, String key, String name) {
        LinearLayout s = ui.col();
        s.addView(ui.space(30));
        s.addView(ui.label(name));
        LinearLayout.LayoutParams lp = Ui.fill();
        lp.topMargin = ui.dp(8);
        s.addView(ui.rule(1.5f), lp);
        col.addView(s, Ui.fill());
        sections.put(key, s);
        names.put(key, name);
    }

    private LinearLayout.LayoutParams topMargin(float dp) {
        LinearLayout.LayoutParams lp = Ui.fill();
        lp.topMargin = ui.dp(dp);
        return lp;
    }

    interface Pick { void at(int i); }
    interface Num { void v(int n); }

    private View chips(String[] labels, int selected, Pick pick) {
        LinearLayout r = ui.row();
        for (int i = 0; i < labels.length; i++) {
            final int k = i;
            r.addView(ui.chip(labels[i], i == selected, v -> pick.at(k)), ui.margins(Ui.wrap(), 0, 0, 8, 0));
        }
        android.widget.HorizontalScrollView h = new android.widget.HorizontalScrollView(this);
        h.setHorizontalScrollBarEnabled(false);
        h.setOverScrollMode(View.OVER_SCROLL_NEVER);
        h.addView(r);
        return h;
    }

    private View numberChips(int[] values, int current, Num num) {
        String[] l = new String[values.length];
        int sel = -1;
        for (int i = 0; i < values.length; i++) {
            l[i] = String.valueOf(values[i]);
            if (values[i] == current) sel = i;
        }
        return chips(l, sel, i -> num.v(values[i]));
    }

    /** Connect Notion: three short steps, two fields, checked before saving. */
    private void notionDialog() {
        LinearLayout box = ui.col();
        box.setPadding(ui.dp(22), ui.dp(4), ui.dp(22), 0);
        box.addView(ui.body("1. Open notion.so/profile/integrations → New integration → copy its key.\n"
                + "2. Open the Notion page for your notes → ••• → Connections → add that integration.\n"
                + "3. Copy the page's link (Share → Copy link)."));
        android.widget.EditText key = ui.field("Integration key", false);
        android.widget.EditText link = ui.field("Page link", false);
        box.addView(key, ui.margins(Ui.fill(), 0, 14, 0, 0));
        box.addView(link, ui.margins(Ui.fill(), 0, 10, 0, 0));
        android.app.AlertDialog.Builder b = ui.dialog().setTitle("Notion").setView(box)
                .setPositiveButton("Connect", (d, w) -> {
                    String k = key.getText().toString().trim();
                    String page = Sync.pageId(link.getText().toString());
                    if (k.isEmpty() || page == null) {
                        Toast.makeText(this, k.isEmpty() ? "Paste the integration key" : "That link has no page in it", Toast.LENGTH_LONG).show();
                        return;
                    }
                    Toast.makeText(this, "Checking…", Toast.LENGTH_SHORT).show();
                    new Thread(() -> {
                        try {
                            String title = Sync.testNotion(k, page);
                            Sync.setNotion(this, k, page);
                            p.edit().putString("notionTitle", title).apply();
                            String msg = Sync.all(this);
                            runOnUiThread(() -> {
                                ui.dialog().setTitle("Connected to " + title).setMessage(msg).setPositiveButton("OK", null).show();
                                rebuild();
                            });
                        } catch (Exception e) {
                            runOnUiThread(() -> ui.dialog().setTitle("Couldn't connect").setMessage(e.getMessage())
                                    .setPositiveButton("OK", null).show());
                        }
                    }).start();
                })
                .setNegativeButton("Cancel", null);
        if (Sync.notionOn(this)) b.setNeutralButton("Disconnect", (d, w) -> { Sync.setNotion(this, null, null); rebuild(); });
        b.show();
    }

    private View valueRow(String name, String value, View.OnClickListener l) { return valueRow(name, value, null, l); }

    /** One gesture: its name, where to make it, and what it does. Tap to choose another action. */
    private View gestureRow(String g) {
        String a = Gestures.action(this, g);
        String value = Gestures.label(this, a);
        if (Gestures.needsHelper(a) && !Gestures.helperOn(this)) value += " · allow it first";
        return valueRow(Gestures.name(g), value, Gestures.hint(g), v -> {
            String[] keys = Gestures.ACTIONS;
            String[] labels = new String[keys.length + 1];
            for (int i = 0; i < keys.length; i++) labels[i] = Gestures.label(this, keys[i]);
            labels[keys.length] = "Open an app…";
            ui.dialog().setTitle(Gestures.name(g)).setItems(labels, (d, w) -> {
                if (w < keys.length) {
                    Gestures.set(this, g, keys[w]);
                    rebuild();
                    return;
                }
                List<Apps.App> apps = Apps.load(this);
                String[] names = new String[apps.size()];
                for (int i = 0; i < names.length; i++) names[i] = apps.get(i).label;
                ui.dialog().setTitle("Open which app?").setItems(names, (d2, k) -> {
                    Gestures.set(this, g, "app:" + apps.get(k).pkg);
                    rebuild();
                }).setNegativeButton("Cancel", null).show();
            }).setNegativeButton("Cancel", null).show();
        });
    }

    /**
     * One setting: its name with a short note under it on the left, its value on the right.
     * The whole row is the button. Rows sit between thin lines, like a list on paper.
     */
    private View valueRow(String name, String value, String help, View.OnClickListener l) {
        LinearLayout r = ui.row();
        r.setTag("row");
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(ui.dp(58));
        r.setPadding(0, ui.dp(12), 0, ui.dp(12));
        LinearLayout text = ui.col();
        text.setTag("rowText");
        text.addView(ui.text(name, 17.5f, ui.serif, ui.fg));
        if (help != null && !help.isEmpty()) text.addView(helpText(help), topMargin(3));
        r.addView(text, Ui.weight(1));
        TextView v = ui.text(value + "  ›", 15, ui.sans, ui.muted);
        v.setGravity(Gravity.END);
        v.setMaxWidth(ui.dp(260));
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        r.addView(v, ui.margins(Ui.wrap(), 16, 0, 0, 0));
        ui.press(r);
        r.setOnClickListener(l);
        return r;
    }

    private View toggle(String name, String key, boolean def, String help) {
        boolean on = p.getBoolean(key, def);
        return valueRow(name, on ? "On" : "Off", help, v -> { p.edit().putBoolean(key, !on).apply(); rebuild(); });
    }

    /** A small heading over a group of choices (chips, themes, the provider table). */
    private TextView caption(String s) {
        TextView t = ui.label(s);
        t.setTag("caption");
        return t;
    }

    /** Small grey words that explain a setting. */
    private TextView helpText(String s) {
        TextView t = ui.meta(s);
        t.setTag("help");
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    /**
     * Evens out the page: a note right under a row joins that row, rows are divided by
     * thin lines, and every other gap comes from one small scale (8 / 14 / 24 dp).
     */
    private void tidy(LinearLayout col) {
        // 1. Notes that follow a row become part of it.
        for (int i = 0; i + 1 < col.getChildCount(); i++) {
            View a = col.getChildAt(i), b = col.getChildAt(i + 1);
            if ("row".equals(a.getTag()) && "help".equals(b.getTag())) {
                col.removeViewAt(i + 1);
                View text = a.findViewWithTag("rowText");
                if (text instanceof LinearLayout) ((LinearLayout) text).addView(b, topMargin(3));
                i--;
            }
        }
        // 2. Lines between neighbouring rows, and a calm rhythm for everything else.
        for (int i = 0; i < col.getChildCount(); i++) {
            View v = col.getChildAt(i);
            if (!(v.getLayoutParams() instanceof LinearLayout.LayoutParams)) continue;
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) v.getLayoutParams();
            View prev = i > 0 ? col.getChildAt(i - 1) : null;
            Object t = v.getTag(), pt = prev == null ? null : prev.getTag();
            if (sections.containsValue(v) || prev == null || "div".equals(t)) continue;
            boolean prevIsHead = sections.containsValue(prev) || i <= 2;
            if ("row".equals(t)) {
                if ("row".equals(pt)) {
                    View d = new View(this);
                    d.setTag("div");
                    d.setBackgroundColor(ui.mono ? ui.fg : ui.soft);
                    LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ui.dp(1)));
                    col.addView(d, i, dl);
                    i++;
                    lp.topMargin = 0;
                } else {
                    lp.topMargin = ui.dp(prevIsHead ? 8 : 14);
                }
            } else if ("help".equals(t)) {
                lp.topMargin = ui.dp(prevIsHead ? 10 : "help".equals(pt) ? 8 : 24);
            } else if ("caption".equals(t)) {
                lp.topMargin = ui.dp(prevIsHead ? 12 : 28);
            } else {
                lp.topMargin = ui.dp(prevIsHead ? 12 : "caption".equals(pt) ? 10 : "help".equals(pt) ? 10 : 16);
            }
            v.setLayoutParams(lp);
        }
    }

    private void pickRole(String role) {
        List<Apps.App> all = Apps.load(this);
        String[] names = new String[all.size() + 1];
        names[0] = "Automatic (Boox app if installed)";
        for (int i = 0; i < all.size(); i++) names[i + 1] = all.get(i).label;
        ui.dialog().setTitle(Apps.roleName(role)).setItems(names, (d, w) -> {
            if (w == 0) p.edit().remove("role_" + role).apply();
            else Apps.setRole(this, role, all.get(w - 1).pkg);
            Apps.clearCache();
            rebuild();
        }).setNegativeButton("Cancel", null).show();
    }

    /** Lists every Boox screen other apps may open, to try and assign. */
    private void booxScreens() {
        List<android.content.ComponentName> all = Boox.screens(this);
        if (all.isEmpty()) {
            ui.dialog().setMessage("Margin couldn't see any Boox screens it is allowed to open. "
                    + "Notebook and Library will open the Boox home screen instead.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        // Likely ones first.
        java.util.Collections.sort(all, (a, b) -> Integer.compare(rank(a), rank(b)));
        String[] names = new String[all.size()];
        for (int i = 0; i < names.length; i++) {
            android.content.ComponentName cn = all.get(i);
            String cls = cn.getClassName();
            names[i] = cls.substring(cls.lastIndexOf('.') + 1) + "  (" + cn.getPackageName() + ")";
        }
        ui.dialog().setTitle("Boox screens").setItems(names, (d, w) -> {
            android.content.ComponentName cn = all.get(w);
            ui.dialog().setTitle(names[w])
                    .setItems(new String[]{"Try it", "Use for Notebook", "Use for Library"}, (x, y) -> {
                        if (y == 0) {
                            if (!Boox.open(this, cn)) Toast.makeText(this, "Boox didn't allow that one", Toast.LENGTH_SHORT).show();
                        } else {
                            Apps.setRole(this, y == 1 ? Apps.NOTES : Apps.LIBRARY, cn.flattenToShortString());
                            Apps.clearCache();
                            rebuild();
                        }
                    }).show();
        }).setNegativeButton("Close", null).show();
    }

    private static int rank(android.content.ComponentName cn) {
        String n = cn.getClassName().toLowerCase(java.util.Locale.ROOT);
        if (n.contains("note")) return 0;
        if (n.contains("library")) return 1;
        if (n.contains("main") || n.contains("home")) return 2;
        return 3;
    }

    private boolean isHome() {
        RoleManager rm = getSystemService(RoleManager.class);
        return rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME) && rm.isRoleHeld(RoleManager.ROLE_HOME);
    }

    private void askForHome() {
        RoleManager rm = getSystemService(RoleManager.class);
        try {
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_HOME);
                return;
            }
        } catch (Exception ignored) {}
        try { startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); }
        catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_HOME && res != RESULT_OK && !isHome()) {
            // Some devices ignore the role dialog: fall back to the system Home setting.
            try { startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); } catch (Exception ignored) {}
            return;
        }
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        try {
            switch (req) {
                case REQ_FOLDER:
                    Library.keepFolder(this, u);
                    p.edit().putLong("libraryScanned", 0).apply();
                    break;
                case Sync.REQ_FOLDER:
                    Sync.setFolder(this, u);
                    Toast.makeText(this, "Notes will be copied to " + Sync.folderName(this), Toast.LENGTH_SHORT).show();
                    new Thread(() -> Sync.all(this)).start();
                    break;
                case Backup.REQ_NOTES:
                    Backup.writeTo(this, u, Backup.notesMarkdown(this));
                    Toast.makeText(this, "Notes exported", Toast.LENGTH_SHORT).show();
                    break;
                case Backup.REQ_EXPORT:
                    Backup.writeTo(this, u, Backup.everything(this));
                    Toast.makeText(this, "Backup saved", Toast.LENGTH_SHORT).show();
                    break;
                case Backup.REQ_IMPORT:
                    Backup.restore(this, Backup.readFrom(this, u));
                    Toast.makeText(this, "Restored", Toast.LENGTH_SHORT).show();
                    break;
                default:
            }
        } catch (Exception e) {
            Toast.makeText(this, "That didn't work: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) Ui.tuckNavigation(this);
    }
}
