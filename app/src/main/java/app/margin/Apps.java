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
            case NOTES: return "Handwriting";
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
            case NOTES: return new String[]{"com.onyx.android.note", "com.onyx.note",
                    "com.steadfastinnovation.android.projectpapyrus", "com.microsoft.office.onenote",
                    "com.samsung.android.app.notes", "com.google.android.keep", "net.gsantner.markor"};
            case LIBRARY: return new String[]{"com.onyx.android.library", "com.onyx.library",
                    "com.onyx.igetshop", "org.koreader.launcher", "com.amazon.kindle"};
            case CALENDAR: return new String[]{"com.onyx.calendar", "com.onyx.android.calendar",
                    "org.fossify.calendar", "com.google.android.calendar", "com.android.calendar"};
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

    /** The app chosen for a role: your choice, else the first known app installed. */
    static String rolePkg(Context c, String role) {
        String chosen = Store.prefs(c).getString("role_" + role, null);
        if (chosen != null && installed(c, chosen)) return chosen;
        for (String p : candidates(role)) if (installed(c, p)) return p;
        return null;
    }

    static String roleLabel(Context c, String role) {
        String p = rolePkg(c, role);
        if (p != null) return label(c, p);
        return category(role) != null ? "System default" : "Not set";
    }

    static void setRole(Context c, String role, String pkg) {
        Store.prefs(c).edit().putString("role_" + role, pkg).apply();
    }

    /** Opens the app for a role. Returns false when nothing could be opened. */
    static boolean openRole(Activity a, String role) {
        String p = rolePkg(a, role);
        if (p != null && openPkg(a, p)) return true;
        String cat = category(role);
        if (cat != null) {
            try {
                Intent i = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, cat);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                a.startActivity(i);
                return true;
            } catch (ActivityNotFoundException ignored) {}
        }
        return false;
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

    static List<String> pinned(Context c) {
        String s = Store.prefs(c).getString("pinned", null);
        List<String> out = new ArrayList<>();
        if (s == null) {
            // First run: pin the roles that exist.
            for (String r : new String[]{READER, NOTES, CALENDAR, BROWSER}) {
                String p = rolePkg(c, r);
                if (p != null && !out.contains(p)) out.add(p);
            }
            return out;
        }
        for (String p : s.split(",")) if (!p.isEmpty() && installed(c, p)) out.add(p);
        return out;
    }

    static void setPinned(Context c, List<String> pkgs) {
        Store.prefs(c).edit().putString("pinned", String.join(",", pkgs)).apply();
    }

    static void togglePin(Context c, String pkg) {
        List<String> p = pinned(c);
        if (p.contains(pkg)) p.remove(pkg);
        else if (p.size() < 8) p.add(pkg);
        setPinned(c, p);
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
        if (pkg.equals(rolePkg(c, READER)) || pkg.equals(rolePkg(c, LIBRARY))) return "read";
        if (pkg.equals(rolePkg(c, NOTES))) return "write";
        for (String s : READING_EXTRA) if (s.equals(pkg)) return "read";
        for (String s : WRITING_EXTRA) if (s.equals(pkg)) return "write";
        return "";
    }

    static void setKind(Context c, String pkg, String kind) {
        Store.prefs(c).edit().putString("kind_" + pkg, kind).apply();
    }
}
