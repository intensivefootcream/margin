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
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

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
        jumpTo = getIntent().getStringExtra("section");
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

        // Home screen.
        section(col, "home", "Home screen");
        boolean isHome = isHome();
        ui.add(col, ui.body(isHome ? "Margin is your home screen." : "Margin isn't your home screen yet."), 6);
        if (!isHome) {
            ui.add(col, ui.solid("Make Margin my home screen", v -> askForHome()), 10);
            ui.add(col, ui.meta("If your tablet doesn't offer the choice, connect it to a computer and run:\n"
                    + "adb shell cmd package set-home-activity app.margin/.MainActivity"), 8);
        }
        ui.add(col, ui.meta("Boox may put apps it thinks are unused to sleep, which hides them from other "
                + "launchers. In the Boox app list, set the apps you use to never freeze."), 8);
        ui.add(col, toggle("Hide Android's button bar", "hideNavBar", Ui.buttonNavigation(this),
                "Margin's tab bar takes the bottom. Swipe up from the bottom edge to show Back, Home and Recents."), 14);
        ui.add(col, toggle("Day summary", "dayBrief", true,
                "3–4 sentences under the date, written by your AI from your intention, calendar, tasks and reading. "
                + (Ai.ready(this) ? "" : "Needs AI to be set up.")), 14);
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
        ui.add(col, ui.meta(PenJournal.about(tpl)), 0);
        ui.add(col, toggle("Show Schedule on Home", "showCalendar", true,
                "Today's events from the calendars on this tablet. Only your AI sees them, for the day summary and Plan my day."), 4);

        // Look.
        section(col, "look", "Look");
        boolean ink = p.getBoolean("ink", false);
        col.addView(chips(new String[]{"Paper", "Ink (dark)"}, ink ? 1 : 0,
                i -> { p.edit().putBoolean("ink", i == 1).apply(); rebuild(); }), topMargin(10));
        ui.add(col, ui.meta("Text size"), 14);
        float sc = p.getFloat("textScale", 1f);
        col.addView(chips(new String[]{"Normal", "Large", "Larger"}, sc > 1.25f ? 2 : sc > 1.05f ? 1 : 0,
                i -> { p.edit().putFloat("textScale", i == 2 ? 1.3f : i == 1 ? 1.15f : 1f).apply(); rebuild(); }), topMargin(6));
        ui.add(col, ui.meta("Accent (shows in colour on Kaleido screens, grey on black-and-white ones)"), 14);
        String[] acc = {"red", "blue", "green", "none"};
        String a = p.getString("accent", "red");
        int ai = 0;
        for (int i = 0; i < acc.length; i++) if (acc[i].equals(a)) ai = i;
        col.addView(chips(new String[]{"Red", "Blue", "Green", "Black"}, ai,
                i -> { p.edit().putString("accent", acc[i]).apply(); rebuild(); }), topMargin(6));
        ui.add(col, toggle("Colour app icons", "colorIcons", false, "Off keeps icons in calm greys."), 14);
        ui.add(col, toggle("Clean the screen when changing pages", "cleanOnPage", false,
                "A short black flash that clears e-ink ghosting. You can also tap any page title."), 14);

        // Apps for each role.
        section(col, "apps", "Your apps");
        ui.add(col, ui.meta("Margin uses Boox's own apps when it finds them. Tap to choose another."), 4);
        for (String role : Apps.ROLES) {
            ui.add(col, valueRow(Apps.roleName(role), Apps.roleLabel(this, role), v -> pickRole(role)), 4);
        }
        if (Boox.isBoox(this)) {
            ui.add(col, valueRow("Find Boox screens", "Notes, Library…", v -> booxScreens()), 8);
            ui.add(col, ui.meta("Boox keeps Notes and Library inside its own home app. If Handwrite or Library "
                    + "doesn't open the right screen, try the ones listed here and pick the one that works."), 2);
        }

        // Books.
        section(col, "books", "Books");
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

        // Goals and activity.
        section(col, "goals", "Daily goals");
        ui.add(col, ui.meta("Reading, minutes a day"), 4);
        int[] rg = {15, 30, 45, 60, 90};
        col.addView(numberChips(rg, p.getInt("goalRead", 30), v -> { p.edit().putInt("goalRead", v).apply(); rebuild(); }), topMargin(6));
        ui.add(col, ui.meta("Writing, minutes a day"), 14);
        int[] wg = {10, 15, 30, 45, 60};
        col.addView(numberChips(wg, p.getInt("goalWrite", 15), v -> { p.edit().putInt("goalWrite", v).apply(); rebuild(); }), topMargin(6));
        boolean usage = Usage.allowed(this);
        ui.add(col, valueRow("Count my reading and writing", usage ? "On" : "Off", v -> {
            try { startActivity(Usage.settingsIntent(this)); }
            catch (Exception e) { startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); }
        }), 14);
        ui.add(col, ui.meta("Uses Android's Usage access to add up time in reading apps (like NeoReader) and "
                + "writing apps (like Boox Notes). Without it, Home shows focus time only. Nothing leaves the tablet. "
                + "Long-press any app in Apps to say whether it counts as reading or writing."), 4);

        // Focus.
        section(col, "focus", "Focus");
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

        // AI.
        aiSection(col);

        // Tasks from Google Tasks and Microsoft To Do (once this copy can sign in).
        if (TaskSync.available(this)) {
            section(col, "tasks", "Tasks");
            ui.add(col, ui.meta("Show tasks from Google Tasks and Microsoft To Do with Margin's own, in one list on Home. "
                    + "Off until you add an account. Tasks go straight between this tablet and Google or Microsoft."), 4);
            for (org.json.JSONObject ta : TaskSync.accounts(this)) ui.add(col, accountCard(ta), 14);
            LinearLayout adds = ui.row();
            adds.addView(ui.button("+ Google Tasks", v -> addAccount(TaskSync.GOOGLE)), ui.margins(Ui.weight(1), 0, 0, 6, 0));
            adds.addView(ui.button("+ Microsoft To Do", v -> addAccount(TaskSync.MICROSOFT)), ui.margins(Ui.weight(1), 6, 0, 0, 0));
            ui.add(col, adds, 14);
            ui.add(col, ui.meta("Add as many accounts as you like, even two from the same service."), 6);
            if (TaskSync.any(this)) {
                ui.add(col, valueRow("New tasks go to", TaskSync.targetName(this), v -> pickTaskTarget()), 12);
                ui.add(col, ui.meta("Typed tasks go there. Handwritten ones stay in Margin."), 0);
                ui.add(col, ui.button("Sync now", v -> {
                    Toast.makeText(this, "Syncing…", Toast.LENGTH_SHORT).show();
                    TaskSync.refresh(this, true, err -> runOnUiThread(() -> {
                        Toast.makeText(this, err == null ? "Tasks are up to date" : err, Toast.LENGTH_LONG).show();
                        rebuild();
                    }));
                }), 14);
            }
            ui.add(col, valueRow("Sign-in app IDs", TaskSync.ownId(this, TaskSync.GOOGLE) || TaskSync.ownId(this, TaskSync.MICROSOFT)
                    ? "Your own" : "Built in", v -> appIdDialog()), 10);
            ui.add(col, ui.meta("Optional: use your own Google or Microsoft app ID instead of Margin's."), 0);
        }

        // Sync notes to the user's own cloud.
        section(col, "sync", "Sync notes");
        ui.add(col, ui.meta("Every time you save, Margin copies the note to places you own. Nothing goes through Margin."), 4);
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
        ui.add(col, ui.meta("Each note as a Markdown file. Pick a folder your cloud app syncs (Boox Cloud, Dropbox, Drive, Syncthing…)."), 0);
        String nt = p.getString("notionTitle", null);
        ui.add(col, valueRow("Notion", Sync.notionOn(this) ? (nt != null ? nt : "On") : "Off", v -> notionDialog()), 8);
        ui.add(col, ui.meta("Each note becomes a page inside a Notion page you choose."), 0);
        ui.add(col, valueRow("Google Keep", "Send from a note", v -> ui.dialog().setTitle("Google Keep")
                .setMessage("Google doesn't let apps sync with personal Keep accounts. In a note, tap More → Send to Keep or another app.")
                .setPositiveButton("OK", null).show()), 8);
        if (Sync.any(this)) {
            ui.add(col, ui.button("Copy all notes now", v -> {
                Toast.makeText(this, "Copying…", Toast.LENGTH_SHORT).show();
                new Thread(() -> {
                    String msg = Sync.all(this);
                    runOnUiThread(() -> ui.dialog().setMessage(msg).setPositiveButton("OK", null).show());
                }).start();
            }), 12);
        }

        // Backup.
        section(col, "backup", "Your data");
        ui.add(col, ui.meta("Everything stays on this tablet. Keep a copy wherever you like."), 4);
        LinearLayout r = ui.row();
        r.addView(ui.button("Export notes", v -> startActivityForResult(
                Backup.createIntent("Margin notes.md", "text/markdown"), Backup.REQ_NOTES)), ui.margins(Ui.weight(1), 0, 0, 6, 0));
        r.addView(ui.button("Back up all", v -> startActivityForResult(
                Backup.createIntent("Margin backup " + Store.dayKey(System.currentTimeMillis()) + ".json",
                        "application/json"), Backup.REQ_EXPORT)), ui.margins(Ui.weight(1), 6, 0, 6, 0));
        r.addView(ui.button("Restore", v -> startActivityForResult(Backup.openIntent(), Backup.REQ_IMPORT)),
                ui.margins(Ui.weight(1), 6, 0, 0, 0));
        ui.add(col, r, 10);
        ui.add(col, ui.meta("Backups never include your AI keys. Restoring adds notes and tasks to the ones you have."), 8);

        // About.
        section(col, "about", "About");
        ui.add(col, ui.body("Margin " + BuildConfig.VERSION_NAME + ". A quiet launcher for e-ink tablets: read more, "
                + "write more, stay focused and organised."), 6);
        ui.add(col, ui.meta("No accounts, no ads, no tracking. Notes, tasks and settings live only on this "
                + "tablet. The only data that leaves it is what you send to the AI provider you set up, "
                + "directly and encrypted. Free and open source (MIT)."), 8);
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
        setContentView(ui.page(sv, 680));
    }

    /** The list of groups: each one a row with an icon, a name and what it holds. */
    private void index(LinearLayout col) {
        String ai = Ai.ready(this) ? Ai.name(Ai.provider(this)) : "Not set up";
        String sync = Sync.notionOn(this) && Sync.folder(this) != null ? "Notion and a folder"
                : Sync.notionOn(this) ? "Notion" : Sync.folder(this) != null ? "Folder: " + Sync.folderName(this) : "Off";
        String look = (p.getBoolean("ink", false) ? "Ink" : "Paper") + " · " + accentName();
        Object[] tasksRow = {"tasks", "Tasks", R.drawable.ic_tasks, taskSub()};
        Object[][][] groups = {
                {{"home", "Home screen", R.drawable.ic_home_cfg, "Day summary, handwriting, journal, schedule"},
                 {"look", "Look", R.drawable.ic_palette, look},
                 {"apps", "Your apps", R.drawable.ic_nav_apps, "Reader, Boox Notes, Library, calendar"},
                 {"books", "Books", R.drawable.ic_nav_read, Library.hasFolders(this) ? "Your book folders" : "No folder yet"}},
                {{"goals", "Daily goals", R.drawable.ic_target, "Read " + p.getInt("goalRead", 30) + " min · Write " + p.getInt("goalWrite", 15) + " min"},
                 {"focus", "Focus", R.drawable.ic_nav_focus, "Timer and Do Not Disturb"}},
                TaskSync.available(this)
                        ? new Object[][]{{"ai", "AI", R.drawable.ic_nav_ask, ai}, tasksRow, {"sync", "Sync notes", R.drawable.ic_cloud, sync}}
                        : new Object[][]{{"ai", "AI", R.drawable.ic_nav_ask, ai}, {"sync", "Sync notes", R.drawable.ic_cloud, sync}},
                {{"backup", "Your data", R.drawable.ic_box, "Export, back up, restore"},
                 {"about", "About", R.drawable.ic_info, "Margin " + BuildConfig.VERSION_NAME}},
        };
        for (Object[][] g : groups) {
            LinearLayout card = ui.col();
            card.setBackground(ui.box(ui.muted, 1f, ui.bg, 14));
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
        ui.add(col, ui.meta("Bring your own key. Margin talks to the provider directly; there is no Margin "
                + "server. You pay the provider for what you use (usually cents a day)."), 4);
        ui.add(col, toggle("Read my handwriting", "aiHandwriting", true,
                "Handwritten tasks, intentions and journal pages are sent to your AI as pictures and come back as text, "
                + "so the summary, Plan my day and search can use them."), 10);
        String[] names = {"Claude", "OpenAI", "Gemini", "OpenRouter", "Other"};
        int sel = 0;
        for (int i = 0; i < Ai.PROVIDERS.length; i++) if (Ai.PROVIDERS[i].equals(aiProvider)) sel = i;
        col.addView(chips(names, sel, i -> {
            aiProvider = Ai.PROVIDERS[i];
            p.edit().putString("aiProvider", aiProvider).apply();
            rebuild();
        }), topMargin(10));
        String pv = aiProvider;
        ui.add(col, ui.heading(Ai.name(pv)), 14);

        if (Ai.CUSTOM.equals(pv)) {
            ui.add(col, ui.meta("Any server that speaks the OpenAI chat format: Ollama, LM Studio, llama.cpp, "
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
        ui.add(col, valueRow("Model", model, v -> editModel(pv)), 10);
        LinearLayout tr = ui.row();
        tr.addView(ui.button("Choose from list", v -> loadModels(pv)), ui.margins(Ui.weight(1), 0, 0, 6, 0));
        tr.addView(ui.button("Test", v -> {
            if (!pv.equals(Ai.provider(this))) p.edit().putString("aiProvider", pv).apply();
            AiRun.ask(this, ui, "Reply with one short friendly sentence confirming you're connected.",
                    a -> AiRun.show(this, ui, "Connected", a, "OK", () -> {}, null, null));
        }), ui.margins(Ui.weight(1), 6, 0, 0, 0));
        ui.add(col, tr, 8);
        ui.add(col, ui.meta("Your key is encrypted with this tablet's hardware keystore and is never included "
                + "in backups. What you ask, and the notes or tasks an action names, are sent to "
                + Ai.name(pv) + " under its own privacy terms."), 10);
        ui.add(col, ui.meta("Tip: select text in any app (NeoReader, the browser) and choose “Ask Margin”."), 8);
    }

    private void editModel(String pv) {
        EditText e = ui.field(Ai.defaultModel(pv), false);
        e.setTypeface(ui.sans);
        e.setText(Ai.model(this, pv));
        LinearLayout f = ui.col();
        f.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0);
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
            try { list = Ai.models(this, pv); } catch (Ai.AiException e) { err = e.getMessage(); }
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

    // ---- task accounts ----------------------------------------------------------

    private View accountCard(org.json.JSONObject a) {
        LinearLayout card = ui.col();
        card.setBackground(ui.box(ui.muted, 1f, ui.bg, 14));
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
            card.addView(ui.meta("Signed out. Sign in again to keep these tasks up to date."), topMargin(8));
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
        box.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0);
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

    private View valueRow(String name, String value, View.OnClickListener l) {
        LinearLayout r = ui.row();
        r.setMinimumHeight(ui.dp(54));
        r.setPadding(0, ui.dp(6), 0, ui.dp(6));
        TextView n = ui.text(name, 17.5f, ui.serif, ui.fg);
        r.addView(n, Ui.weight(1));
        TextView v = ui.text(value + "  ›", 15, ui.sans, ui.muted);
        v.setGravity(Gravity.END);
        v.setMaxWidth(ui.dp(300));
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        r.addView(v, Ui.wrap());
        ui.press(r);
        r.setOnClickListener(l);
        return r;
    }

    private View toggle(String name, String key, boolean def, String help) {
        boolean on = p.getBoolean(key, def);
        LinearLayout c = ui.col();
        c.addView(valueRow(name, on ? "On" : "Off", v -> { p.edit().putBoolean(key, !on).apply(); rebuild(); }));
        if (help != null) c.addView(ui.meta(help));
        return c;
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
                    + "Handwrite and Library will open the Boox home screen instead.")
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
                    .setItems(new String[]{"Try it", "Use for Handwrite", "Use for Library"}, (x, y) -> {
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
