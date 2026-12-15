package app.margin;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Copies each note, every time it's saved, to places the user owns:
 *  - a folder they pick (a cloud drive's folder, a synced folder, a memory card), as Markdown;
 *  - a Notion page of theirs, through their own Notion connection key.
 * No Margin server in between. Google Keep has no API for personal accounts, so Keep
 * is reached through the share sheet instead.
 */
final class Sync {
    private Sync() {}

    static final int REQ_FOLDER = 61;
    private static final String NOTION_VERSION = "2022-06-28";
    private static final ExecutorService ONE = Executors.newSingleThreadExecutor();

    // ---- settings -----------------------------------------------------------

    static String folder(Context c) { return Store.prefs(c).getString("syncFolder", null); }

    static void setFolder(Context c, Uri tree) {
        if (tree == null) {
            String old = folder(c);
            if (old != null) {
                try {
                    c.getContentResolver().releasePersistableUriPermission(Uri.parse(old),
                            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION | android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                } catch (Exception ignored) {}
            }
            Store.prefs(c).edit().remove("syncFolder").apply();
            return;
        }
        c.getContentResolver().takePersistableUriPermission(tree,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION | android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        Store.prefs(c).edit().putString("syncFolder", tree.toString()).apply();
    }

    static String folderName(Context c) {
        String f = folder(c);
        if (f == null) return null;
        String id = DocumentsContract.getTreeDocumentId(Uri.parse(f));
        int colon = id.lastIndexOf(':');
        String name = colon >= 0 ? id.substring(colon + 1) : id;
        return name.isEmpty() ? "Main storage" : name;
    }

    static boolean notionOn(Context c) {
        return Secret.has(c, "notion") && Store.prefs(c).getString("notionPage", null) != null;
    }

    /** The 32-character page id inside a Notion page link, or null. */
    static String pageId(String link) {
        if (link == null) return null;
        Matcher m = Pattern.compile("([0-9a-fA-F]{8}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{12})(?:[?#].*)?$")
                .matcher(link.trim());
        if (!m.find()) return null;
        return m.group(1).replace("-", "").toLowerCase(Locale.ROOT);
    }

    static void setNotion(Context c, String key, String page) {
        if (key == null) {
            Secret.put(c, "notion", "");
            Store.prefs(c).edit().remove("notionPage").remove("notionTitle").apply();
            return;
        }
        Secret.put(c, "notion", key.trim());
        Store.prefs(c).edit().putString("notionPage", page).apply();
    }

    static boolean any(Context c) { return folder(c) != null || notionOn(c); }

    // ---- syncing ------------------------------------------------------------

    /** Copies one note in the background. Safe to call on every save. */
    static void note(Context c, JSONObject note) {
        if (!any(c) || note == null) return;
        Context app = c.getApplicationContext();
        String snapshot = note.toString();
        ONE.execute(() -> {
            try {
                JSONObject n = new JSONObject(snapshot);
                push(app, n);
            } catch (Exception ignored) {}
        });
    }

    /** Copies every note. Returns a short summary. Runs on the caller's thread. */
    static String all(Context c) {
        int ok = 0, failed = 0;
        String last = null;
        for (JSONObject n : Store.list(c, Store.NOTES)) {
            try {
                push(c, n);
                ok++;
            } catch (Exception e) {
                failed++;
                last = e.getMessage();
            }
        }
        return failed == 0 ? ok + (ok == 1 ? " note copied." : " notes copied.")
                : ok + " copied, " + failed + " failed: " + last;
    }

    private static void push(Context c, JSONObject n) throws Exception {
        long id = n.optLong("id");
        Exception err = null;
        if (folder(c) != null) {
            try {
                String uri = toFolder(c, n);
                if (uri != null) Store.setNoteField(c, id, "syncFile", uri);
            } catch (Exception e) { err = e; }
        }
        if (notionOn(c)) {
            try {
                String page = toNotion(c, n);
                if (page != null) Store.setNoteField(c, id, "notionId", page);
            } catch (Exception e) { err = e; }
        }
        if (err != null) throw err;
    }

    static String title(JSONObject n) {
        String t = n.optString("title").trim();
        if (t.isEmpty()) {
            String b = n.optString("body").trim();
            int nl = b.indexOf('\n');
            t = nl > 0 ? b.substring(0, nl) : b;
            if (t.length() > 60) t = t.substring(0, 60).trim() + "…";
        }
        return t.isEmpty() ? "Untitled" : t;
    }

    static String markdown(JSONObject n) {
        return "# " + title(n) + "\n\n" + n.optString("body").trim() + "\n";
    }

    // ---- folder -------------------------------------------------------------

    private static String toFolder(Context c, JSONObject n) throws Exception {
        ContentResolver cr = c.getContentResolver();
        Uri tree = Uri.parse(folder(c));
        byte[] data = markdown(n).getBytes(StandardCharsets.UTF_8);
        String existing = n.optString("syncFile", null);
        if (existing != null && !existing.isEmpty()) {
            try (OutputStream out = cr.openOutputStream(Uri.parse(existing), "wt")) {
                if (out != null) {
                    out.write(data);
                    return existing;
                }
            } catch (Exception gone) {
                // Deleted or moved: write a new file below.
            }
        }
        Uri dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        String name = fileName(n);
        Uri file = DocumentsContract.createDocument(cr, dir, "text/markdown", name);
        if (file == null) file = DocumentsContract.createDocument(cr, dir, "text/plain", name + ".md");
        if (file == null) throw new Exception("The folder didn't accept a new file.");
        try (OutputStream out = cr.openOutputStream(file, "wt")) {
            if (out == null) throw new Exception("Couldn't write to the folder.");
            out.write(data);
        }
        return file.toString();
    }

    private static String fileName(JSONObject n) {
        String kind = n.optString("kind");
        String base = "journal".equals(kind) ? n.optString("day", Store.dayKey(n.optLong("updated"))) + " Journal" : title(n);
        base = base.replaceAll("[\\\\/:*?\"<>|\\n\\r\\t]", " ").replaceAll("\\s+", " ").trim();
        if (base.length() > 80) base = base.substring(0, 80).trim();
        return (base.isEmpty() ? "Note" : base) + ".md";
    }

    // ---- Notion -------------------------------------------------------------

    /** Checks the key and page; returns the page's title, or throws with a plain message. */
    static String testNotion(String key, String page) throws Exception {
        JSONObject p = notion("GET", "/v1/pages/" + page, key, null);
        JSONObject props = p.optJSONObject("properties");
        if (props != null) {
            for (java.util.Iterator<String> it = props.keys(); it.hasNext(); ) {
                JSONObject prop = props.optJSONObject(it.next());
                if (prop != null && "title".equals(prop.optString("type"))) {
                    JSONArray t = prop.optJSONArray("title");
                    StringBuilder sb = new StringBuilder();
                    if (t != null) for (int i = 0; i < t.length(); i++) sb.append(t.optJSONObject(i).optString("plain_text"));
                    if (sb.length() > 0) return sb.toString();
                }
            }
        }
        return "your page";
    }

    /** Replaces the note's Notion page (or makes one) under the chosen parent page. */
    private static String toNotion(Context c, JSONObject n) throws Exception {
        String key = Secret.get(c, "notion");
        String parent = Store.prefs(c).getString("notionPage", null);
        if (key == null || key.isEmpty() || parent == null) return null;
        String old = n.optString("notionId", null);

        JSONObject body = new JSONObject();
        body.put("parent", new JSONObject().put("page_id", parent));
        JSONObject titleProp = new JSONObject().put("title", new JSONArray().put(text(title(n))));
        body.put("properties", new JSONObject().put("title", titleProp));
        body.put("icon", new JSONObject().put("type", "emoji").put("emoji",
                "journal".equals(n.optString("kind")) ? "📔" : "highlights".equals(n.optString("kind")) ? "🖍️" : "📝"));
        JSONArray kids = new JSONArray();
        for (String para : n.optString("body").trim().split("\\n\\s*\\n")) {
            String p = para.trim();
            while (!p.isEmpty() && kids.length() < 100) {
                String part = p.length() > 1900 ? p.substring(0, 1900) : p;
                p = p.substring(part.length());
                kids.put(new JSONObject().put("object", "block").put("type", "paragraph")
                        .put("paragraph", new JSONObject().put("rich_text", new JSONArray().put(text(part)))));
            }
        }
        body.put("children", kids);
        JSONObject made = notion("POST", "/v1/pages", key, body);
        String id = made.optString("id", null);
        if (old != null && !old.isEmpty() && !old.equals(id)) {
            try {
                notion("PATCH", "/v1/pages/" + old, key, new JSONObject().put("archived", true));
            } catch (Exception ignored) {
                // Already deleted in Notion: nothing to tidy.
            }
        }
        return id;
    }

    private static JSONObject text(String s) throws Exception {
        return new JSONObject().put("type", "text").put("text", new JSONObject().put("content", s));
    }

    private static JSONObject notion(String method, String path, String key, JSONObject body) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL("https://api.notion.com" + path).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        h.setRequestProperty("Authorization", "Bearer " + key);
        h.setRequestProperty("Notion-Version", NOTION_VERSION);
        h.setRequestProperty("Accept", "application/json");
        try {
            h.setRequestMethod(method);
        } catch (java.net.ProtocolException noPatch) {
            // Some HTTP stacks refuse PATCH; Notion accepts the override header.
            h.setRequestMethod("POST");
            h.setRequestProperty("X-HTTP-Method-Override", method);
        }
        if (body != null) {
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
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
            try { msg = new JSONObject(s).optString("message"); } catch (Exception ignored) {}
            if (code == 401) throw new Exception("Notion didn't accept the key.");
            if (code == 404) throw new Exception("Notion can't see that page. On the page, open ••• → Connections and add your connection.");
            throw new Exception("Notion said: " + (msg.isEmpty() ? "error " + code : msg));
        }
        return s.isEmpty() ? new JSONObject() : new JSONObject(s);
    }
}
