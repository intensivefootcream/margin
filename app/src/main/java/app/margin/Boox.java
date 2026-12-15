package app.margin;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Boox keeps some of its best tools (Notes, Library) inside its own home-screen
 * app rather than as separate apps, so other launchers can't see them in the app
 * list. This class looks inside Boox's packages for screens that can be opened
 * directly, and can always fall back to opening the Boox home screen itself.
 */
final class Boox {
    /** Boox packages Margin is allowed to look into (declared in the manifest). */
    static final String[] PACKAGES = {"com.onyx", "com.onyx.android.note", "com.onyx.note",
            "com.onyx.kreader", "com.onyx.android.library", "com.onyx.library", "com.onyx.dict",
            "com.onyx.android.dict", "com.onyx.calendar", "com.onyx.android.calendar", "com.onyx.neobrowser",
            "com.onyx.android.browser", "com.onyx.appmarket", "com.onyx.igetshop", "com.onyx.gallery",
            "com.onyx.musicplayer", "com.onyx.voicerecorder", "com.onyx.aiassistant", "com.onyx.calculator",
            "com.onyx.clock", "com.onyx.easytransfer", "com.onyx.android.ksync", "com.onyx.mail"};

    private static final String[] SKIP = {"setting", "share", "receiver", "provider", "picker", "export",
            "import", "dialog", "transparent", "test", "debug", "crash", "permission", "lock", "ota", "service",
            "widget", "guide", "login", "account", "splash", "proxy", "dummy"};
    private static final String[] GOOD = {"main", "home", "launcher", "list", "manager", "start", "index", "entry"};

    private Boox() {}

    static boolean isBoox(Context c) {
        for (String p : new String[]{"com.onyx", "com.onyx.kreader"}) if (installed(c, p)) return true;
        return android.os.Build.MANUFACTURER.toLowerCase(Locale.ROOT).contains("onyx");
    }

    static boolean installed(Context c, String pkg) {
        try {
            c.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** Screens inside Boox apps that another app is allowed to open. */
    static List<ComponentName> screens(Context c) {
        List<ComponentName> out = new ArrayList<>();
        PackageManager pm = c.getPackageManager();
        for (String p : PACKAGES) {
            PackageInfo pi;
            try {
                pi = pm.getPackageInfo(p, PackageManager.GET_ACTIVITIES);
            } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                continue;
            }
            if (pi.activities == null) continue;
            for (ActivityInfo a : pi.activities) {
                if (!a.exported || !a.enabled || a.permission != null) continue;
                out.add(new ComponentName(a.packageName, a.name));
            }
        }
        return out;
    }

    /** The best guess at a Boox screen for "note" or "library", or null. */
    static ComponentName find(Context c, String word) {
        ComponentName best = null;
        int bestScore = 0;
        for (ComponentName cn : screens(c)) {
            String n = cn.getClassName().toLowerCase(Locale.ROOT);
            String simple = n.substring(n.lastIndexOf('.') + 1);
            if (!simple.contains(word)) continue;
            boolean skip = false;
            for (String s : SKIP) if (simple.contains(s)) skip = true;
            if (skip) continue;
            int score = 10;
            for (String g : GOOD) if (simple.contains(g)) score += 5;
            if (cn.getPackageName().contains(word)) score += 3;
            score -= simple.length() / 12;
            if (score > bestScore) {
                bestScore = score;
                best = cn;
            }
        }
        return best;
    }

    /** The Boox (or any other) home screen, which holds Boox's Library and Notes. */
    static ComponentName stockHome(Context c) {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ComponentName other = null;
        for (ResolveInfo r : c.getPackageManager().queryIntentActivities(i, 0)) {
            String p = r.activityInfo.packageName;
            if (p.equals(c.getPackageName())) continue;
            ComponentName cn = new ComponentName(p, r.activityInfo.name);
            if (p.startsWith("com.onyx")) return cn;
            if (!p.equals("com.android.settings") && other == null) other = cn;
        }
        return other;
    }

    static boolean open(Activity a, ComponentName cn) {
        if (cn == null) return false;
        Intent i = new Intent(Intent.ACTION_MAIN).setComponent(cn)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            a.startActivity(i);
            a.overridePendingTransition(0, 0);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static boolean openStockHome(Activity a) { return open(a, stockHome(a)); }
}
