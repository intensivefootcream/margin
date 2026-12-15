package app.margin;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;

/**
 * Updates from Margin's own GitHub releases. Margin asks GitHub for the latest release,
 * downloads Margin.apk, checks it is Margin signed with the same key as this copy, and
 * hands it to Android's installer. No server of ours, no account.
 */
final class Updater {
    private Updater() {}

    static final String LATEST = "https://api.github.com/repos/intensivefootcream/margin/releases/latest";
    static final String PAGE = "https://github.com/intensivefootcream/margin/releases/latest";
    static final String OFF = "off", TELL = "tell", AUTO = "auto";
    private static final int JOB = 7301, NOTE = 7302;

    /** What GitHub says the newest release is. */
    static final class Release {
        String version = "", notes = "", apk = "";
        long size;
    }

    interface Got { void got(Release r, String error); }

    static String mode(Context c) { return Store.prefs(c).getString("updates", OFF); }

    static void setMode(Context c, String m) {
        Store.prefs(c).edit().putString("updates", m).apply();
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js != null) js.cancel(JOB);
        schedule(c);
    }

    /** A release found earlier and not installed yet ("" when none). */
    static String ready(Context c) {
        String v = Store.prefs(c).getString("updateReady", "");
        return newer(v, BuildConfig.VERSION_NAME) ? v : "";
    }

    static long lastCheck(Context c) { return Store.prefs(c).getLong("updateChecked", 0); }

    static boolean newer(String a, String b) {
        int[] x = parts(a), y = parts(b);
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? x[i] : 0, q = i < y.length ? y[i] : 0;
            if (p != q) return p > q;
        }
        return false;
    }

    private static int[] parts(String v) {
        String[] s = v.replaceFirst("^[vV]", "").split("[^0-9]+");
        int[] out = new int[s.length];
        for (int i = 0; i < s.length; i++) {
            try { out[i] = s[i].isEmpty() ? 0 : Integer.parseInt(s[i]); } catch (NumberFormatException e) { out[i] = 0; }
        }
        return out;
    }

    /** Blocking: asks GitHub for the latest release. Call off the main thread. */
    static Release latest(Context c) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(LATEST).openConnection();
        try {
            h.setConnectTimeout(15_000);
            h.setReadTimeout(20_000);
            h.setRequestProperty("Accept", "application/vnd.github+json");
            h.setRequestProperty("User-Agent", "Margin/" + BuildConfig.VERSION_NAME);
            int code = h.getResponseCode();
            if (code == 403 || code == 429) throw new Exception("GitHub asked Margin to wait. Try again in an hour.");
            if (code != 200) throw new Exception("GitHub answered " + code + ".");
            JSONObject o = new JSONObject(readAll(h.getInputStream()));
            Release r = new Release();
            r.version = o.optString("tag_name").replaceFirst("^[vV]", "");
            r.notes = o.optString("body");
            JSONArray as = o.optJSONArray("assets");
            for (int i = 0; as != null && i < as.length(); i++) {
                JSONObject a = as.getJSONObject(i);
                if (a.optString("name").endsWith(".apk")) {
                    r.apk = a.optString("browser_download_url");
                    r.size = a.optLong("size");
                    break;
                }
            }
            SharedPreferences.Editor e = Store.prefs(c).edit().putLong("updateChecked", System.currentTimeMillis());
            e.putString("updateReady", newer(r.version, BuildConfig.VERSION_NAME) && !r.apk.isEmpty() ? r.version : "");
            e.apply();
            return r;
        } finally {
            h.disconnect();
        }
    }

    static void check(Context c, Got got) {
        Context app = c.getApplicationContext();
        new Thread(() -> {
            Release r = null;
            String err = null;
            try { r = latest(app); }
            catch (Exception e) { err = e.getMessage() != null && e.getMessage().contains(" ") ? e.getMessage() : "No connection to GitHub."; }
            final Release fr = r;
            final String fe = err;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> got.got(fr, fe));
        }, "margin-update-check").start();
    }

    /** Release notes as calm plain text: no table bars, rules or markdown marks. */
    static String plainNotes(String md) {
        StringBuilder sb = new StringBuilder();
        for (String line : md.split("\n")) {
            String l = line.trim();
            if (l.matches("^\\|?\\s*:?-{3,}.*")) continue;
            if (l.startsWith("|")) {
                l = l.replaceAll("^\\|\\s*|\\s*\\|$", "").replaceAll("\\s*\\|\\s*", " · ");
            }
            l = l.replaceAll("^#+\\s*", "").replace("**", "").replaceAll("\\[([^]]+)]\\([^)]+\\)", "$1");
            if (l.isEmpty() && (sb.length() == 0 || sb.toString().endsWith("\n\n"))) continue;
            sb.append(l).append('\n');
        }
        return sb.toString().trim();
    }

    // ---- download, check, install ------------------------------------------

    interface Step { void step(String message, boolean failed); }

    /** True while the person is waiting in front of the screen (so Android's confirm screen may open). */
    static volatile boolean interactive;

    /** Blocking: downloads, checks and installs. Reports a few words at each step. */
    static void install(Context c, Release r, Step step) {
        Context app = c.getApplicationContext();
        try {
            if (r.apk.isEmpty()) throw new Exception("That release has no Margin.apk.");
            if (!app.getPackageManager().canRequestPackageInstalls())
                throw new Exception("Allow Margin to install updates first (Settings → Permissions).");
            step.step("Downloading Margin " + r.version + "…", false);
            File dir = new File(app.getCacheDir(), "update");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            File apk = new File(dir, "Margin.apk");
            download(r.apk, apk);
            step.step("Checking it's really Margin…", false);
            verify(app, apk);
            step.step("Installing…", false);
            PackageInstaller pi = app.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sp.setAppPackageName(app.getPackageName());
            sp.setSize(apk.length());
            if (Build.VERSION.SDK_INT >= 31) sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
            int id = pi.createSession(sp);
            try (PackageInstaller.Session s = pi.openSession(id)) {
                try (InputStream in = new java.io.FileInputStream(apk); OutputStream out = s.openWrite("Margin.apk", 0, apk.length())) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    s.fsync(out);
                }
                Intent done = new Intent(app, Done.class);
                PendingIntent pend = PendingIntent.getBroadcast(app, id, done,
                        PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0));
                s.commit(pend.getIntentSender());
            }
        } catch (Exception e) {
            step.step(e.getMessage() == null ? "The update didn't work." : e.getMessage(), true);
        }
    }

    private static void download(String url, File to) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        try {
            h.setInstanceFollowRedirects(true);
            h.setConnectTimeout(15_000);
            h.setReadTimeout(60_000);
            h.setRequestProperty("User-Agent", "Margin/" + BuildConfig.VERSION_NAME);
            if (h.getResponseCode() != 200) throw new Exception("The download didn't start (" + h.getResponseCode() + ").");
            try (InputStream in = h.getInputStream(); FileOutputStream out = new FileOutputStream(to)) {
                byte[] buf = new byte[65536];
                long total = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    total += n;
                    if (total > 50_000_000) throw new Exception("That file is far too big to be Margin.");
                }
            }
        } finally {
            h.disconnect();
        }
    }

    /** The file must be Margin, newer than this copy, and signed with this copy's key. */
    @SuppressWarnings("deprecation")
    private static void verify(Context c, File apk) throws Exception {
        PackageManager pm = c.getPackageManager();
        PackageInfo got = pm.getPackageArchiveInfo(apk.getPath(), PackageManager.GET_SIGNING_CERTIFICATES);
        if (got == null || !c.getPackageName().equals(got.packageName)) throw new Exception("The download isn't Margin. Nothing was installed.");
        if (got.getLongVersionCode() <= BuildConfig.VERSION_CODE) throw new Exception("You already have this version or a newer one.");
        PackageInfo mine = pm.getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
        if (got.signingInfo == null || mine.signingInfo == null
                || !sameKeys(got.signingInfo.getApkContentsSigners(), mine.signingInfo.getApkContentsSigners()))
            throw new Exception("The download isn't signed with Margin's key. Nothing was installed.");
    }

    private static boolean sameKeys(Signature[] a, Signature[] b) throws Exception {
        if (a == null || b == null || a.length == 0 || a.length != b.length) return false;
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        for (int i = 0; i < a.length; i++) {
            if (!Arrays.equals(md.digest(a[i].toByteArray()), md.digest(b[i].toByteArray()))) return false;
        }
        return true;
    }

    private static String readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toString("UTF-8");
    }

    /** Android's answer after an install: done, needs a tap to confirm, or failed. */
    public static final class Done extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm == null) return;
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (interactive) {
                    try { c.startActivity(confirm); return; } catch (Exception ignored) {}
                }
                tell(c, "Margin update ready", "Tap to install it.",
                        PendingIntent.getActivity(c, 1, confirm, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
            } else if (status == PackageInstaller.STATUS_SUCCESS) {
                Store.prefs(c).edit().putString("updateReady", "").apply();
            } else if (!interactive) {
                String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                tell(c, "Margin couldn't update", msg == null ? "Open Settings → About to try again." : msg, settings(c));
            } else {
                String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                android.widget.Toast.makeText(c, "Update didn't install" + (msg == null ? "" : ": " + msg),
                        android.widget.Toast.LENGTH_LONG).show();
            }
        }
    }

    // ---- daily check -----------------------------------------------------------

    /** Checks twice a day on any network while updates are on; installs only while the tablet rests. */
    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null) return;
        String m = mode(c);
        if (OFF.equals(m)) { js.cancel(JOB); return; }
        if (js.getPendingJob(JOB) != null) return;
        JobInfo.Builder b = new JobInfo.Builder(JOB, new ComponentName(c, Check.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .setPeriodic(12 * 60 * 60 * 1000L);
        try { js.schedule(b.build()); } catch (Exception ignored) {}
    }

    public static final class Check extends JobService {
        @Override
        public boolean onStartJob(JobParameters params) {
            Context app = getApplicationContext();
            new Thread(() -> {
                try {
                    String m = mode(app);
                    if (OFF.equals(m)) return;
                    Release r = latest(app);
                    if (!newer(r.version, BuildConfig.VERSION_NAME) || r.apk.isEmpty()) return;
                    android.os.PowerManager pw = app.getSystemService(android.os.PowerManager.class);
                    boolean resting = pw != null && !pw.isInteractive();
                    if (AUTO.equals(m) && resting && app.getPackageManager().canRequestPackageInstalls()) {
                        interactive = false;
                        install(app, r, (msg, failed) -> {});
                    } else if (!r.version.equals(Store.prefs(app).getString("updateTold", ""))) {
                        Store.prefs(app).edit().putString("updateTold", r.version).apply();
                        Updater.tell(app, "Margin " + r.version + " is ready",
                                AUTO.equals(m) ? "It installs next time the screen is off, or tap to update now." : "Tap to see what's new and update.",
                                settings(app));
                    }
                } catch (Exception ignored) {
                } finally {
                    jobFinished(params, false);
                }
            }, "margin-update-job").start();
            return true;
        }

        @Override
        public boolean onStopJob(JobParameters params) { return true; }
    }

    private static PendingIntent settings(Context c) {
        return PendingIntent.getActivity(c, 2, new Intent(c, SettingsActivity.class).putExtra("section", "about")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void tell(Context c, String title, String text, PendingIntent tap) {
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel("updates", "Updates", NotificationManager.IMPORTANCE_LOW);
        nm.createNotificationChannel(ch);
        Notification n = new Notification.Builder(c, "updates")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(tap)
                .setAutoCancel(true)
                .build();
        nm.notify(NOTE, n);
    }
}
