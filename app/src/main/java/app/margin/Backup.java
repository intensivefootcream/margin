package app.margin;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Your data, out and back in: notes as one Markdown file, or everything as one
 * JSON backup you can keep wherever you like. API keys are never included.
 */
final class Backup {
    static final int REQ_NOTES = 20, REQ_EXPORT = 21, REQ_IMPORT = 22;

    private Backup() {}

    /** From anywhere: opens settings, which asks where to save the notes file. */
    static void exportNotes(Activity a) {
        a.startActivity(new Intent(a, SettingsActivity.class).putExtra("action", "notes"));
        a.overridePendingTransition(0, 0);
    }

    static Intent createIntent(String name, String mime) {
        return new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(mime).putExtra(Intent.EXTRA_TITLE, name);
    }

    static Intent openIntent() {
        return new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json")
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain",
                        "application/octet-stream"});
    }

    static String notesMarkdown(Context c) {
        StringBuilder sb = new StringBuilder("# Margin notes\n\nExported " + Store.shortDate(System.currentTimeMillis()) + "\n");
        for (JSONObject n : Store.notes(c)) {
            String t = n.optString("title");
            sb.append("\n\n---\n\n## ").append(t.isEmpty() ? "Untitled" : t).append("\n\n");
            sb.append("_").append(n.optString("kind")).append(" · ").append(Store.shortDate(n.optLong("created")))
                    .append("_\n\n").append(n.optString("body").trim()).append("\n");
        }
        return sb.toString();
    }

    static String everything(Context c) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("app", "Margin");
        o.put("version", 1);
        o.put("exported", System.currentTimeMillis());
        o.put("notes", Store.read(c, Store.NOTES));
        o.put("tasks", Store.read(c, Store.TASKS));
        o.put("recent", Store.read(c, Store.RECENT));
        o.put("focus", Store.read(c, Store.FOCUS));
        JSONObject prefs = new JSONObject();
        for (Map.Entry<String, ?> e : Store.prefs(c).getAll().entrySet()) {
            String k = e.getKey();
            if (k.startsWith("secret_")) continue; // never export keys
            Object v = e.getValue();
            if (v instanceof Set) v = new JSONArray((Set<?>) v);
            prefs.put(k, v);
        }
        o.put("prefs", prefs);
        return o.toString(1);
    }

    static void restore(Context c, String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        if (!"Margin".equals(o.optString("app"))) throw new JSONException("Not a Margin backup");
        mergeById(c, Store.NOTES, o.optJSONArray("notes"), "id");
        mergeById(c, Store.TASKS, o.optJSONArray("tasks"), "id");
        if (o.has("focus")) Store.write(c, Store.FOCUS, o.getJSONArray("focus"));
        if (o.has("recent")) Store.write(c, Store.RECENT, o.getJSONArray("recent"));
        JSONObject prefs = o.optJSONObject("prefs");
        if (prefs != null) {
            SharedPreferences.Editor ed = Store.prefs(c).edit();
            JSONArray names = prefs.names();
            for (int i = 0; names != null && i < names.length(); i++) {
                String k = names.getString(i);
                if (k.startsWith("secret_")) continue;
                Object v = prefs.get(k);
                if (v instanceof Boolean) ed.putBoolean(k, (Boolean) v);
                else if (v instanceof Integer) ed.putInt(k, (Integer) v);
                else if (v instanceof Long) ed.putLong(k, (Long) v);
                else if (v instanceof Double) {
                    if ("textScale".equals(k)) ed.putFloat(k, ((Double) v).floatValue());
                    else ed.putLong(k, ((Double) v).longValue());
                } else if (v instanceof JSONArray) {
                    Set<String> s = new java.util.HashSet<>();
                    for (int j = 0; j < ((JSONArray) v).length(); j++) s.add(((JSONArray) v).getString(j));
                    ed.putStringSet(k, s);
                } else ed.putString(k, String.valueOf(v));
            }
            ed.apply();
        }
    }

    private static void mergeById(Context c, String file, JSONArray incoming, String key) {
        if (incoming == null) return;
        List<JSONObject> mine = Store.list(c, file);
        java.util.Set<Long> have = new java.util.HashSet<>();
        for (JSONObject m : mine) have.add(m.optLong(key));
        for (int i = 0; i < incoming.length(); i++) {
            JSONObject x = incoming.optJSONObject(i);
            if (x != null && !have.contains(x.optLong(key))) mine.add(x);
        }
        Store.save(c, file, mine);
    }

    static void writeTo(Context c, Uri uri, String text) throws IOException {
        try (OutputStream out = c.getContentResolver().openOutputStream(uri, "wt")) {
            if (out == null) throw new IOException("no stream");
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    static String readFrom(Context c, Uri uri) throws IOException {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("no stream");
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        }
    }
}
