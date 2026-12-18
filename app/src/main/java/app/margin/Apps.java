package app.margin;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Process;
import android.os.UserHandle;
import android.provider.Settings;
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Finds and opens apps. Boox's own apps are preferred for each role (reader,
 * handwriting, library...), then any app that declares that role, and you can
 * point every role at any app you like.
 */
final class Apps {
    static final class App {
        final String label, pkg;
        final ComponentName cn;
        final UserHandle user;

        App(String label, ComponentName cn, UserHandle user) {
            this.label = label;
            this.cn = cn;
            this.pkg = cn.getPackageName();
            this.user = user;
        }
    }

    // Roles shown on the home screen and in settings.
    static final String READER = "reader", NOTES = "notes", LIBRARY = "library",
            CALENDAR = "calendar", BROWSER = "browser", DICT = "dict";

    static final String[] ROLES = {READER, NOTES, LIBRARY, CALENDAR, BROWSER, DICT};

    static String roleName(String role) {
        switch (role) {
            case READER: return "Reader";
            case NOTES: return "Notebook";
            case LIBRARY: return "Book library";
            case CALENDAR: return "Calendar";
            case BROWSER: return "Browser";
            default: return "Dictionary";
        }
    }

    /** Known packages per role, best first. Boox (Onyx) apps lead, then common e-ink choices. */
    static String[] candidates(String role) {
        switch (role) {
            case READER: return new String[]{"com.onyx.kreader", "org.koreader.launcher",
                    "org.koreader.launcher.fdroid", "com.amazon.kindle", "com.flyersoft.moonreaderp",
                    "com.flyersoft.moonreader", "org.readera", "com.kobobooks.android",
                    "com.google.android.apps.books", "com.pocketbook.reader"};
            // Only Boox's own apps are picked automatically; choose any other app in settings.
            case NOTES: return new String[]{"com.onyx.android.note", "com.onyx.note"};
            case LIBRARY: return new String[]{"com.onyx.android.library", "com.onyx.library"};
            // A calendar that keeps events in Android's calendar store first; Boox's is a notebook.
            case CALENDAR: return new String[]{"com.google.android.calendar", "com.microsoft.office.outlook",
                    "org.fossify.calendar", "ws.xsoh.etar", "com.android.calendar",
                    "com.onyx.calendar", "com.onyx.android.calendar"};
            case BROWSER: return new String[]{"com.onyx.neobrowser", "com.onyx.android.browser",
                    "org.mozilla.firefox", "com.android.chrome", "com.brave.browser"};
            default: return new String[]{"com.onyx.dict", "com.onyx.android.dict",
                    "livio.pack.lang.en_US", "com.socialnmobile.colordict"};
        }
    }

    /** Android's own category for a role, used when no known app is installed. */
    static String category(String role) {
        switch (role) {
            case CALENDAR: return Intent.CATEGORY_APP_CALENDAR;
            case BROWSER: return Intent.CATEGORY_APP_BROWSER;
            default: return null;
        }
    }

    /** Reading and writing apps, for "minutes read / written today". */
    static final String[] READING_EXTRA = {"com.onyx.kreader", "org.koreader.launcher",
            "org.koreader.launcher.fdroid", "com.amazon.kindle", "com.flyersoft.moonreaderp",
            "com.flyersoft.moonreader", "org.readera", "com.kobobooks.android",
            "com.google.android.apps.books", "com.pocketbook.reader", "com.audible.application",
            "com.onyx.android.library", "com.instapaper.android", "com.reader.pocket"};
    static final String[] WRITING_EXTRA = {"com.onyx.android.note", "com.onyx.note",
            "com.steadfastinnovation.android.projectpapyrus", "com.microsoft.office.onenote",
            "net.gsantner.markor", "com.google.android.keep", "md.obsidian",
            "com.google.android.apps.docs.editors.docs", "com.microsoft.office.word"};

    private Apps() {}

    /** Every launchable app except Margin and the ones you hid, sorted by name. */
    static List<App> load(Context c) {
        LauncherApps la = c.getSystemService(LauncherApps.class);
        Set<String> hidden = hidden(c);
        List<App> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<UserHandle> users = new ArrayList<>();
        users.add(Process.myUserHandle());
        try {
            for (UserHandle u : la.getProfiles()) if (!users.contains(u)) users.add(u);
        } catch (SecurityException ignored) {}
        for (UserHandle u : users) {
            List<LauncherActivityInfo> list;
            try {
                list = la.getActivityList(null, u);
            } catch (SecurityException e) {
                continue;
            }
            for (LauncherActivityInfo i : list) {
                ComponentName cn = i.getComponentName();
                if (cn.getPackageName().equals(c.getPackageName())) continue;
                String key = cn.flattenToString() + "@" + u.hashCode();
                if (!seen.add(key)) continue;
                if (hidden.contains(cn.getPackageName())) continue;
                out.add(new App(i.getLabel().toString(), cn, u));
            }
        }
        final Collator col = Collator.getInstance();
        col.setStrength(Collator.PRIMARY);
        Collections.sort(out, (a, b) -> col.compare(a.label, b.label));
        return out;
    }

    static boolean installed(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        return c.getPackageManager().getLaunchIntentForPackage(pkg) != null;
    }

    static String label(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    private static final java.util.Map<String, String> AUTO = new java.util.HashMap<>();

    /** Forget cached guesses after apps change. */
    static void clearCache() { synchronized (AUTO) { AUTO.clear(); } }

    /**
     * What a role opens: your choice, else Boox's own app or screen, else a known
     * app. A package name, or "package/class" for a screen inside a Boox app.
     */
    static String roleValue(Context c, String role) {
        String chosen = Store.prefs(c).getString("role_" + role, null);
        if (chosen != null && valid(c, chosen)) return chosen;
        synchronized (AUTO) {
            if (AUTO.containsKey(role)) return AUTO.get(role);
        }
        String v = null;
        if (NOTES.equals(role) || LIBRARY.equals(role)) {
            ComponentName cn = Boox.find(c, NOTES.equals(role) ? "note" : "library");
            if (cn != null) v = cn.flattenToShortString();
        }
        if (v == null) for (String p : candidates(role)) if (installed(c, p)) { v = p; break; }
        synchronized (AUTO) { AUTO.put(role, v); }
        return v;
    }

    static boolean valid(Context c, String v) {
        ComponentName cn = v.contains("/") ? ComponentName.unflattenFromString(v) : null;
        if (cn == null) return installed(c, v);
        try {
            c.getPackageManager().getActivityInfo(cn, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** The package behind a role, or null. */
    static String rolePkg(Context c, String role) {
        String v = roleValue(c, role);
        if (v == null) return null;
        int slash = v.indexOf('/');
        return slash < 0 ? v : v.substring(0, slash);
    }

    static String roleLabel(Context c, String role) {
        String v = roleValue(c, role);
        if (v != null) {
            if (v.contains("/") && v.startsWith("com.onyx")) {
                return NOTES.equals(role) ? "Boox Notes" : LIBRARY.equals(role) ? "Boox Library" : label(c, rolePkg(c, role));
            }
            return label(c, rolePkg(c, role));
        }
        if ((NOTES.equals(role) || LIBRARY.equals(role)) && Boox.stockHome(c) != null) return "Boox home screen";
        return category(role) != null ? "System default" : "Not set";
    }

    /** Short name for the dock. */
    static String roleShort(Context c, String role) {
        switch (role) {
            case NOTES: return "Notes";
            case LIBRARY: return "Library";
            case READER: {
                String p = rolePkg(c, role);
                return p == null ? "Reader" : label(c, p);
            }
            case CALENDAR: return "Calendar";
            case BROWSER: return "Browser";
            default: return "Dictionary";
        }
    }

    static void setRole(Context c, String role, String value) {
        Store.prefs(c).edit().putString("role_" + role, value).apply();
    }

    /** Opens the app for a role. Returns false when nothing could be opened. */
    static boolean openRole(Activity a, String role) {
        String v = roleValue(a, role);
        if (v != null) {
            if (v.contains("/")) {
                if (Boox.open(a, ComponentName.unflattenFromString(v))) return true;
            } else if (openPkg(a, v)) return true;
        }
        String cat = category(role);
        if (cat != null) {
            try {
                Intent i = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, cat);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                a.startActivity(i);
                return true;
            } catch (ActivityNotFoundException ignored) {}
        }
        if ((NOTES.equals(role) || LIBRARY.equals(role)) && Boox.openStockHome(a)) {
            Toast.makeText(a, (NOTES.equals(role) ? "Notes" : "Library") + " is on the Boox home screen",
                    Toast.LENGTH_LONG).show();
            return true;
        }
        return false;
    }

    private static String memoCache;
    private static long memoAt;

    /**
     * Boox's Calendar Memo (a handwritten planner, not an Android calendar), or null when
     * this tablet has none. Found by Boox package names, else by an app called "… Memo"
     * from Onyx. Looked up at most once a minute.
     */
    static String memoPkg(Context c) {
        long now = System.currentTimeMillis();
        if (now - memoAt < 60_000) return memoCache;
        memoAt = now;
        memoCache = null;
        android.content.pm.PackageManager pm = c.getPackageManager();
        for (String p : new String[]{"com.onyx.calendar", "com.onyx.android.calendar", "com.onyx.calendarmemo", "com.onyx.memo"}) {
            if (pm.getLaunchIntentForPackage(p) != null) { memoCache = p; return p; }
        }
        try {
            LauncherApps la = c.getSystemService(LauncherApps.class);
            for (LauncherActivityInfo i : la.getActivityList(null, Process.myUserHandle())) {
                String pkg = i.getComponentName().getPackageName();
                String label = i.getLabel().toString().toLowerCase(java.util.Locale.ROOT);
                if (pkg.startsWith("com.onyx") && (label.contains("memo") || label.contains("calendar"))) {
                    memoCache = pkg;
                    return pkg;
                }
            }
        } catch (RuntimeException ignored) {}
        return null;
    }

    static boolean openPkg(Activity a, String pkg) {
        Intent i = a.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return false;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            a.startActivity(i);
            a.overridePendingTransition(0, 0);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    static void open(Activity a, App app) {
        try {
            LauncherApps la = a.getSystemService(LauncherApps.class);
            la.startMainActivity(app.cn, app.user, null, null);
            a.overridePendingTransition(0, 0);
        } catch (ActivityNotFoundException | SecurityException e) {
            if (!openPkg(a, app.pkg)) Toast.makeText(a, "Couldn't open " + app.label, Toast.LENGTH_SHORT).show();
        }
    }

    static void appInfo(Activity a, String pkg) {
        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { a.startActivity(i); } catch (ActivityNotFoundException ignored) {}
    }

    // ---- pinned, hidden, reading/writing tags --------------------------------

    /** Dock entries: "role:notes" style roles or package names. Max 6. */
    static List<String> dock(Context c) {
        String s = Store.prefs(c).getString("dock", null);
        List<String> out = new ArrayList<>();
        if (s == null) {
            for (String r : new String[]{LIBRARY, NOTES, READER, CALENDAR, BROWSER}) {
                if (roleValue(c, r) != null || category(r) != null
                        || ((LIBRARY.equals(r) || NOTES.equals(r)) && Boox.stockHome(c) != null)) out.add("role:" + r);
            }
            return out;
        }
        for (String p : s.split(",")) {
            if (p.isEmpty()) continue;
            if (p.startsWith("role:") || installed(c, p)) out.add(p);
        }
        return out;
    }

    static void setDock(Context c, List<String> items) {
        Store.prefs(c).edit().putString("dock", String.join(",", items)).apply();
    }

    static boolean inDock(Context c, String pkg) { return dock(c).contains(pkg); }

    /** Adds or removes an app; returns false when the dock is full. */
    static boolean toggleDock(Context c, String pkg) {
        List<String> d = dock(c);
        if (d.contains(pkg)) d.remove(pkg);
        else if (d.size() >= 6) return false;
        else d.add(pkg);
        setDock(c, d);
        return true;
    }

    static Set<String> hidden(Context c) {
        return new HashSet<>(Store.prefs(c).getStringSet("hidden", new HashSet<>()));
    }

    static void setHidden(Context c, String pkg, boolean hide) {
        Set<String> h = hidden(c);
        if (hide) h.add(pkg); else h.remove(pkg);
        Store.prefs(c).edit().putStringSet("hidden", h).apply();
    }

    /** "read", "write" or "" for an app, from your tags, the roles and the known lists. */
    static String kind(Context c, String pkg) {
        SharedPreferences p = Store.prefs(c);
        String tag = p.getString("kind_" + pkg, null);
        if (tag != null) return tag;
        if (!pkg.equals("com.onyx")) { // the Boox home app holds everything; don't count it
            if (pkg.equals(rolePkg(c, READER)) || pkg.equals(rolePkg(c, LIBRARY))) return "read";
            if (pkg.equals(rolePkg(c, NOTES))) return "write";
        }
        for (String s : READING_EXTRA) if (s.equals(pkg)) return "read";
        for (String s : WRITING_EXTRA) if (s.equals(pkg)) return "write";
        return "";
    }

    static void setKind(Context c, String pkg, String kind) {
        Store.prefs(c).edit().putString("kind_" + pkg, kind).apply();
    }
}
