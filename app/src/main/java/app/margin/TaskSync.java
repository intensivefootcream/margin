package app.margin;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tasks from Google Tasks and Microsoft To Do, shown with Margin's own tasks.
 * Off until the user adds an account. Each account signs in in the browser
 * (OAuth with PKCE, no secret in the app); its refresh token is encrypted with
 * the Android Keystore. Tasks go straight between the tablet and Google or Microsoft.
 */
final class TaskSync {
    static final String GOOGLE = "google", MICROSOFT = "microsoft";
    static final String REDIRECT_GOOGLE = "app.margin:/oauth2redirect";
    static final String REDIRECT_MICROSOFT = "app.margin://auth";
    static final String REMOTE = "remote_tasks.json";

    private static final String G_AUTH = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final String G_TOKEN = "https://oauth2.googleapis.com/token";
    private static final String G_API = "https://tasks.googleapis.com/tasks/v1";
    private static final String G_SCOPE = "openid email https://www.googleapis.com/auth/tasks";
    private static final String M_AUTH = "https://login.microsoftonline.com/common/oauth2/v2.0/authorize";
    private static final String M_TOKEN = "https://login.microsoftonline.com/common/oauth2/v2.0/token";
    private static final String M_API = "https://graph.microsoft.com/v1.0";
    private static final String M_SCOPE = "openid email profile offline_access Tasks.ReadWrite";

    private static final ExecutorService ONE = Executors.newSingleThreadExecutor();
    private static final Map<String, String[]> TOKENS = new HashMap<>(); // account id → {token, expiresAt}
    private static volatile boolean running;
    /** Whether the last fetch changed anything, so Home only redraws when it must. */
    static volatile boolean changed;

    interface Done { void done(String error); }

    private TaskSync() {}

    static String name(String p) { return GOOGLE.equals(p) ? "Google Tasks" : "Microsoft To Do"; }

    // ---- app IDs ------------------------------------------------------------

    /** The user's own app ID if they set one, otherwise the one built into Margin. */
    static String clientId(Context c, String p) {
        String own = Store.prefs(c).getString("clientId_" + p, "").trim();
        if (!own.isEmpty()) return own;
        return GOOGLE.equals(p) ? BuildConfig.GOOGLE_CLIENT_ID : BuildConfig.MICROSOFT_CLIENT_ID;
    }

    /** Task sync shows in Settings once this copy of Margin can sign in somewhere, or accounts exist. */
    static boolean available(Context c) {
        return !clientId(c, GOOGLE).isEmpty() || !clientId(c, MICROSOFT).isEmpty() || any(c);
    }

    static boolean ownId(Context c, String p) { return !Store.prefs(c).getString("clientId_" + p, "").trim().isEmpty(); }

    // ---- accounts -----------------------------------------------------------

    static List<JSONObject> accounts(Context c) {
        List<JSONObject> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Store.prefs(c).getString("taskAccounts", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getJSONObject(i));
        } catch (Exception ignored) {}
        return out;
    }

    static void saveAccounts(Context c, List<JSONObject> list) {
        JSONArray a = new JSONArray();
        for (JSONObject o : list) a.put(o);
        Store.prefs(c).edit().putString("taskAccounts", a.toString()).apply();
    }

    static boolean any(Context c) { return !accounts(c).isEmpty(); }

    static JSONObject account(Context c, String id) {
        for (JSONObject a : accounts(c)) if (a.optString("id").equals(id)) return a;
        return null;
    }

    static void remove(Context c, String id) {
        List<JSONObject> list = accounts(c);
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).optString("id").equals(id)) list.remove(i);
        saveAccounts(c, list);
        Secret.put(c, "tasks_" + id, "");
        synchronized (TOKENS) { TOKENS.remove(id); }
        if (target(c).startsWith(id + "|")) Store.prefs(c).edit().remove("taskTarget").apply();
        List<JSONObject> cache = Store.list(c, REMOTE);
        for (int i = cache.size() - 1; i >= 0; i--) if (cache.get(i).optString("acct").equals(id)) cache.remove(i);
        Store.save(c, REMOTE, cache);
    }

    static void setListOn(Context c, String acct, String list, boolean on) {
        List<JSONObject> all = accounts(c);
        for (JSONObject a : all) {
            if (!a.optString("id").equals(acct)) continue;
            JSONArray ls = a.optJSONArray("lists");
            if (ls == null) continue;
            for (int i = 0; i < ls.length(); i++) {
                JSONObject l = ls.optJSONObject(i);
                if (l != null && l.optString("id").equals(list)) try { l.put("on", on); } catch (Exception ignored) {}
            }
        }
        saveAccounts(c, all);
        Store.prefs(c).edit().putLong("tasksFetched", 0).apply();
    }

    /** "accountId|listId" where new typed tasks go, or "" for Margin itself. */
    static String target(Context c) { return Store.prefs(c).getString("taskTarget", ""); }

    static String targetName(Context c) {
        String t = target(c);
        if (t.isEmpty()) return "Margin";
        String[] p = t.split("\\|", 2);
        JSONObject a = account(c, p[0]);
        if (a == null || p.length < 2) return "Margin";
        return listTitle(a, p[1]) + " · " + name(a.optString("provider"));
    }

    static String listTitle(JSONObject a, String list) {
        JSONArray ls = a.optJSONArray("lists");
        if (ls != null) for (int i = 0; i < ls.length(); i++) {
            JSONObject l = ls.optJSONObject(i);
            if (l != null && l.optString("id").equals(list)) return l.optString("title");
        }
        return "List";
    }

    // ---- sign in ------------------------------------------------------------

    /** Opens the provider's sign-in page in the browser; AuthActivity gets the answer. */
    static void signIn(Activity a, String provider) {
        String verifier = random(48);
        String state = random(16);
        Store.prefs(a).edit().putString("authProvider", provider).putString("authState", state)
                .putString("authVerifier", verifier).apply();
        String challenge;
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            challenge = Base64.encodeToString(h, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        } catch (Exception e) {
            return;
        }
        boolean g = GOOGLE.equals(provider);
        String url = (g ? G_AUTH : M_AUTH)
                + "?client_id=" + enc(clientId(a, provider))
                + "&redirect_uri=" + enc(g ? REDIRECT_GOOGLE : REDIRECT_MICROSOFT)
                + "&response_type=code"
                + "&scope=" + enc(g ? G_SCOPE : M_SCOPE)
                + "&code_challenge=" + challenge + "&code_challenge_method=S256"
                + "&state=" + state
                + "&prompt=select_account"
                + (g ? "" : "&response_mode=query");
        a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
    }

    /** Finishes sign-in with the browser's answer and adds the account. Runs off the main thread. */
    static JSONObject finish(Context c, Uri answer) throws Exception {
        SharedPreferences p = Store.prefs(c);
        String provider = p.getString("authProvider", "");
        String state = p.getString("authState", "");
        String verifier = p.getString("authVerifier", "");
        p.edit().remove("authState").remove("authVerifier").apply();
        String err = answer.getQueryParameter("error");
        if (err != null) {
            if ("access_denied".equals(err)) throw new Exception("Sign-in was cancelled.");
            String d = answer.getQueryParameter("error_description");
            throw new Exception("Sign-in didn't finish: " + (d != null ? d : err));
        }
        String code = answer.getQueryParameter("code");
        if (code == null || state.isEmpty() || !state.equals(answer.getQueryParameter("state"))) {
            throw new Exception("This sign-in link has expired. Please try again from Settings.");
        }
        boolean g = GOOGLE.equals(provider);
        String form = "client_id=" + enc(clientId(c, provider))
                + "&code=" + enc(code)
                + "&code_verifier=" + enc(verifier)
                + "&grant_type=authorization_code"
                + "&redirect_uri=" + enc(g ? REDIRECT_GOOGLE : REDIRECT_MICROSOFT)
                + (g ? "" : "&scope=" + enc(M_SCOPE));
        JSONObject t = http("POST", g ? G_TOKEN : M_TOKEN, null, form, true);
        String refresh = t.optString("refresh_token");
        if (refresh.isEmpty()) throw new Exception(name(provider) + " didn't allow offline access. Please try again.");
        JSONObject claims = idClaims(t.optString("id_token"));
        String email = claims.optString("email", claims.optString("preferred_username", name(provider)));

        // One account per email and service: signing in again just renews it.
        List<JSONObject> all = accounts(c);
        JSONObject acct = null;
        for (JSONObject a : all) {
            if (a.optString("provider").equals(provider) && a.optString("email").equalsIgnoreCase(email)) acct = a;
        }
        if (acct == null) {
            acct = new JSONObject().put("id", "a" + Store.newId()).put("provider", provider).put("email", email);
            all.add(acct);
        }
        acct.put("needsSignIn", false);
        String id = acct.optString("id");
        Secret.put(c, "tasks_" + id, refresh);
        synchronized (TOKENS) {
            TOKENS.put(id, new String[]{t.optString("access_token"),
                    String.valueOf(System.currentTimeMillis() + (t.optLong("expires_in", 3000) - 120) * 1000)});
        }
        // Lists: keep the user's choices, every new list starts on.
        JSONArray old = acct.optJSONArray("lists");
        Map<String, Boolean> was = new HashMap<>();
        if (old != null) for (int i = 0; i < old.length(); i++) {
            JSONObject l = old.optJSONObject(i);
            if (l != null) was.put(l.optString("id"), l.optBoolean("on", true));
        }
        JSONArray lists = new JSONArray();
        for (String[] l : fetchLists(provider, t.optString("access_token"))) {
            Boolean on = was.get(l[0]);
            lists.put(new JSONObject().put("id", l[0]).put("title", l[1]).put("on", on == null || on));
        }
        acct.put("lists", lists);
        saveAccounts(c, all);
        p.edit().putLong("tasksFetched", 0).apply();
        return acct;
    }

    private static JSONObject idClaims(String jwt) {
        try {
            String[] parts = jwt.split("\\.");
            byte[] b = Base64.decode(parts[1], Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            return new JSONObject(new String(b, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /** A fresh access token, renewed with the stored refresh token when needed. */
    private static String token(Context c, JSONObject acct) throws Exception {
        String id = acct.optString("id");
        synchronized (TOKENS) {
            String[] t = TOKENS.get(id);
            if (t != null && Long.parseLong(t[1]) > System.currentTimeMillis()) return t[0];
        }
        String provider = acct.optString("provider");
        String refresh = Secret.get(c, "tasks_" + id);
        if (refresh.isEmpty()) throw new SignInNeeded();
        boolean g = GOOGLE.equals(provider);
        String form = "client_id=" + enc(clientId(c, provider))
                + "&grant_type=refresh_token&refresh_token=" + enc(refresh)
                + (g ? "" : "&scope=" + enc(M_SCOPE));
        JSONObject t;
        try {
            t = http("POST", g ? G_TOKEN : M_TOKEN, null, form, true);
        } catch (HttpError e) {
            if (e.code == 400 || e.code == 401) throw new SignInNeeded();
            throw e;
        }
        String next = t.optString("refresh_token");
        if (!next.isEmpty() && !next.equals(refresh)) Secret.put(c, "tasks_" + id, next);
        String access = t.optString("access_token");
        synchronized (TOKENS) {
            TOKENS.put(id, new String[]{access,
                    String.valueOf(System.currentTimeMillis() + (t.optLong("expires_in", 3000) - 120) * 1000)});
        }
        return access;
    }

    static final class SignInNeeded extends Exception {
        SignInNeeded() { super("Please sign in again."); }
    }

    private static void markSignIn(Context c, String id, boolean needed) {
        List<JSONObject> all = accounts(c);
        for (JSONObject a : all) if (a.optString("id").equals(id)) try { a.put("needsSignIn", needed); } catch (Exception ignored) {}
        saveAccounts(c, all);
    }

    // ---- reading ------------------------------------------------------------

    private static List<String[]> fetchLists(String provider, String token) throws Exception {
        List<String[]> out = new ArrayList<>();
        if (GOOGLE.equals(provider)) {
            JSONArray items = http("GET", G_API + "/users/@me/lists?maxResults=100", token, null, false).optJSONArray("items");
            if (items != null) for (int i = 0; i < items.length(); i++) {
                JSONObject l = items.getJSONObject(i);
                out.add(new String[]{l.optString("id"), l.optString("title")});
            }
        } else {
            JSONArray items = http("GET", M_API + "/me/todo/lists", token, null, false).optJSONArray("value");
            if (items != null) for (int i = 0; i < items.length(); i++) {
                JSONObject l = items.getJSONObject(i);
                if ("flaggedEmails".equals(l.optString("wellknownListName"))) continue;
                out.add(new String[]{l.optString("id"), l.optString("displayName")});
            }
        }
        return out;
    }

    /** Fetches open tasks from every account in the background (at most every few minutes). */
    static void refresh(Context c, boolean force, Done done) {
        if (running || !any(c)) return;
        Context app = c.getApplicationContext();
        SharedPreferences p = Store.prefs(app);
        if (!force && System.currentTimeMillis() - p.getLong("tasksFetched", 0) < 4 * 60_000L) return;
        running = true;
        ONE.execute(() -> {
            String error = null;
            try {
                error = fetchAll(app);
                p.edit().putLong("tasksFetched", System.currentTimeMillis()).apply();
            } finally {
                running = false;
                if (done != null) done.done(error);
            }
        });
    }

    private static String fetchAll(Context c) {
        List<JSONObject> out = new ArrayList<>();
        String today = Store.dayKey(System.currentTimeMillis());
        // Keep tasks ticked off today, and accounts that couldn't be reached, as they were.
        List<JSONObject> old = Store.list(c, REMOTE);
        String error = null;
        for (JSONObject acct : accounts(c)) {
            String id = acct.optString("id");
            String provider = acct.optString("provider");
            try {
                String token = token(c, acct);
                List<JSONObject> got = new ArrayList<>();
                JSONArray lists = acct.optJSONArray("lists");
                if (lists != null) for (int i = 0; i < lists.length(); i++) {
                    JSONObject l = lists.getJSONObject(i);
                    if (!l.optBoolean("on", true)) continue;
                    got.addAll(fetchTasks(provider, token, id, l.optString("id"), l.optString("title")));
                }
                for (JSONObject o : old) {
                    if (o.optString("acct").equals(id) && o.optBoolean("done") && today.equals(Store.dayKey(o.optLong("doneAt")))) got.add(o);
                }
                out.addAll(got);
                if (acct.optBoolean("needsSignIn")) markSignIn(c, id, false);
            } catch (SignInNeeded e) {
                markSignIn(c, id, true);
                error = "Sign in to " + acct.optString("email") + " again in Settings → Tasks.";
            } catch (Exception e) {
                for (JSONObject o : old) if (o.optString("acct").equals(id)) out.add(o);
                if (error == null) error = name(provider) + " couldn't be reached.";
            }
        }
        JSONArray before = Store.read(c, REMOTE);
        JSONArray after = new JSONArray();
        for (JSONObject o : out) after.put(o);
        changed = !before.toString().equals(after.toString());
        if (changed) Store.write(c, REMOTE, after);
        return error;
    }

    private static List<JSONObject> fetchTasks(String provider, String token, String acct, String list, String title) throws Exception {
        List<JSONObject> out = new ArrayList<>();
        if (GOOGLE.equals(provider)) {
            String url = G_API + "/lists/" + enc(list) + "/tasks?showCompleted=false&showHidden=false&maxResults=100";
            JSONArray items = http("GET", url, token, null, false).optJSONArray("items");
            if (items != null) for (int i = 0; i < items.length(); i++) {
                JSONObject t = items.getJSONObject(i);
                if (t.optString("title").trim().isEmpty() || t.has("parent")) continue;
                String due = t.optString("due");
                out.add(item(provider, acct, list, title, t.optString("id"), t.optString("title"),
                        due.length() >= 10 ? due.substring(0, 10) : "", t.optString("position")));
            }
        } else {
            String url = M_API + "/me/todo/lists/" + enc(list) + "/tasks?$top=100&$filter=" + enc("status ne 'completed'");
            JSONArray items = http("GET", url, token, null, false).optJSONArray("value");
            if (items != null) for (int i = 0; i < items.length(); i++) {
                JSONObject t = items.getJSONObject(i);
                if (t.optString("title").trim().isEmpty()) continue;
                JSONObject d = t.optJSONObject("dueDateTime");
                String due = d == null ? "" : d.optString("dateTime");
                out.add(item(provider, acct, list, title, t.optString("id"), t.optString("title"),
                        due.length() >= 10 ? due.substring(0, 10) : "", t.optString("createdDateTime")));
            }
        }
        return out;
    }

    private static JSONObject item(String provider, String acct, String list, String listTitle, String rid,
                                   String text, String due, String order) throws Exception {
        return new JSONObject().put("remote", true).put("provider", provider).put("acct", acct).put("list", list)
                .put("tag", listTitle).put("rid", rid).put("text", text.trim()).put("due", due).put("order", order)
                .put("id", (acct + "|" + rid).hashCode()).put("done", false);
    }

    /**
     * Remote tasks for Home: due today, overdue or undated (later ones wait for their day),
     * plus the ones ticked off today.
     */
    static List<JSONObject> today(Context c) {
        List<JSONObject> out = new ArrayList<>();
        if (!any(c)) return out;
        String today = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(new java.util.Date());
        for (JSONObject t : Store.list(c, REMOTE)) {
            String due = t.optString("due");
            if (!due.isEmpty() && due.compareTo(today) > 0 && !t.optBoolean("done")) continue;
            out.add(t);
        }
        Collections.sort(out, (a, b) -> {
            String da = a.optString("due"), db = b.optString("due");
            if (da.isEmpty() != db.isEmpty()) return da.isEmpty() ? 1 : -1;
            int d = da.compareTo(db);
            return d != 0 ? d : a.optString("order").compareTo(b.optString("order"));
        });
        return out;
    }

    /** Margin's tasks and the synced ones together: open first, then done today. */
    static List<JSONObject> merged(Context c) {
        List<JSONObject> local = Store.tasksToday(c);
        List<JSONObject> remote = today(c);
        List<JSONObject> out = new ArrayList<>();
        for (JSONObject t : local) if (!t.optBoolean("done")) out.add(t);
        for (JSONObject t : remote) if (!t.optBoolean("done")) out.add(t);
        for (JSONObject t : local) if (t.optBoolean("done")) out.add(t);
        for (JSONObject t : remote) if (t.optBoolean("done")) out.add(t);
        return out;
    }

    static boolean needsSignIn(Context c) {
        for (JSONObject a : accounts(c)) if (a.optBoolean("needsSignIn")) return true;
        return false;
    }

    // ---- changing -----------------------------------------------------------

    /** Ticks a synced task on or off: on the tablet at once, then at Google or Microsoft. */
    static void toggle(Context c, JSONObject t, Done done) {
        boolean nowDone = !t.optBoolean("done");
        List<JSONObject> cache = Store.list(c, REMOTE);
        for (JSONObject o : cache) {
            if (o.optString("rid").equals(t.optString("rid")) && o.optString("acct").equals(t.optString("acct"))) {
                try { o.put("done", nowDone).put("doneAt", nowDone ? System.currentTimeMillis() : 0); } catch (Exception ignored) {}
            }
        }
        Store.save(c, REMOTE, cache);
        JSONObject body = new JSONObject();
        try {
            if (GOOGLE.equals(t.optString("provider"))) {
                body.put("status", nowDone ? "completed" : "needsAction");
                if (!nowDone) body.put("completed", JSONObject.NULL);
            } else {
                body.put("status", nowDone ? "completed" : "notStarted");
            }
        } catch (Exception ignored) {}
        change(c, t, "PATCH", body, done);
    }

    static void rename(Context c, JSONObject t, String title, Done done) {
        List<JSONObject> cache = Store.list(c, REMOTE);
        for (JSONObject o : cache) {
            if (o.optString("rid").equals(t.optString("rid"))) try { o.put("text", title); } catch (Exception ignored) {}
        }
        Store.save(c, REMOTE, cache);
        JSONObject body = new JSONObject();
        try { body.put("title", title); } catch (Exception ignored) {}
        change(c, t, "PATCH", body, done);
    }

    static void delete(Context c, JSONObject t, Done done) {
        List<JSONObject> cache = Store.list(c, REMOTE);
        for (int i = cache.size() - 1; i >= 0; i--) {
            if (cache.get(i).optString("rid").equals(t.optString("rid"))) cache.remove(i);
        }
        Store.save(c, REMOTE, cache);
        change(c, t, "DELETE", null, done);
    }

    /** Adds a task to a list. */
    static void add(Context c, String acctId, String list, String title, Done done) {
        Context app = c.getApplicationContext();
        ONE.execute(() -> {
            String error = null;
            try {
                JSONObject acct = account(app, acctId);
                if (acct == null) throw new Exception("That account was removed.");
                String token = token(app, acct);
                JSONObject body = new JSONObject().put("title", title);
                boolean g = GOOGLE.equals(acct.optString("provider"));
                JSONObject made = http("POST", g ? G_API + "/lists/" + enc(list) + "/tasks"
                        : M_API + "/me/todo/lists/" + enc(list) + "/tasks", token, body.toString(), false);
                List<JSONObject> cache = Store.list(app, REMOTE);
                cache.add(0, item(acct.optString("provider"), acctId, list, listTitle(acct, list),
                        made.optString("id"), title, "", ""));
                Store.save(app, REMOTE, cache);
            } catch (SignInNeeded e) {
                markSignIn(app, acctId, true);
                error = "Please sign in again in Settings → Tasks.";
            } catch (Exception e) {
                error = e.getMessage();
            }
            if (done != null) done.done(error);
        });
    }

    private static void change(Context c, JSONObject t, String method, JSONObject body, Done done) {
        Context app = c.getApplicationContext();
        ONE.execute(() -> {
            String error = null;
            try {
                JSONObject acct = account(app, t.optString("acct"));
                if (acct == null) throw new Exception("That account was removed.");
                String token = token(app, acct);
                String list = enc(t.optString("list")), rid = enc(t.optString("rid"));
                if (GOOGLE.equals(acct.optString("provider"))) {
                    http(method, G_API + "/lists/" + list + "/tasks/" + rid, token, body == null ? null : body.toString(), false);
                } else if ("PATCH".equals(method)) {
                    // Android's HTTP stack has no PATCH, so it goes in a Graph batch.
                    JSONObject req = new JSONObject().put("id", "1").put("method", "PATCH")
                            .put("url", "/me/todo/lists/" + list + "/tasks/" + rid)
                            .put("headers", new JSONObject().put("Content-Type", "application/json"))
                            .put("body", body);
                    JSONObject r = http("POST", M_API + "/$batch", token,
                            new JSONObject().put("requests", new JSONArray().put(req)).toString(), false);
                    JSONArray rs = r.optJSONArray("responses");
                    int st = rs == null || rs.length() == 0 ? 500 : rs.getJSONObject(0).optInt("status", 500);
                    if (st >= 300) throw new Exception("Microsoft To Do said no (" + st + ").");
                } else {
                    http(method, M_API + "/me/todo/lists/" + list + "/tasks/" + rid, token, null, false);
                }
            } catch (SignInNeeded e) {
                markSignIn(app, t.optString("acct"), true);
                error = "Please sign in again in Settings → Tasks.";
            } catch (Exception e) {
                error = e.getMessage() == null ? "Couldn't reach " + name(t.optString("provider")) + "." : e.getMessage();
            }
            if (done != null) done.done(error);
        });
    }

    // ---- HTTP ---------------------------------------------------------------

    static final class HttpError extends Exception {
        final int code;
        HttpError(int code, String msg) { super(msg); this.code = code; }
    }

    private static JSONObject http(String method, String url, String token, String body, boolean form) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        h.setRequestProperty("Accept", "application/json");
        if (token != null) h.setRequestProperty("Authorization", "Bearer " + token);
        try {
            h.setRequestMethod(method);
        } catch (java.net.ProtocolException noPatch) {
            // Some HTTP stacks refuse PATCH; Google APIs take it as a POST with this header.
            h.setRequestMethod("POST");
            h.setRequestProperty("X-HTTP-Method-Override", method);
        }
        if (body != null) {
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", form ? "application/x-www-form-urlencoded" : "application/json");
            try (OutputStream o = h.getOutputStream()) { o.write(body.getBytes(StandardCharsets.UTF_8)); }
        }
        int code = h.getResponseCode();
        InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        if (in != null) {
            byte[] b = new byte[8192];
            int r;
            while ((r = in.read(b)) > 0) buf.write(b, 0, r);
            in.close();
        }
        String s = buf.toString("UTF-8");
        if (code >= 400) {
            String msg = "";
            try {
                JSONObject e = new JSONObject(s);
                Object err = e.opt("error");
                if (err instanceof JSONObject) msg = ((JSONObject) err).optString("message");
                if (msg.isEmpty()) msg = e.optString("error_description", e.optString("error"));
            } catch (Exception ignored) {}
            throw new HttpError(code, msg.isEmpty() ? "Error " + code : msg);
        }
        if (s.trim().isEmpty()) return new JSONObject();
        return new JSONObject(s);
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (Exception e) { return s; }
    }

    private static String random(int bytes) {
        byte[] b = new byte[bytes];
        new SecureRandom().nextBytes(b);
        return Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }
}
