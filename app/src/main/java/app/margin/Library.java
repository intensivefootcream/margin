package app.margin;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.webkit.MimeTypeMap;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Your books, from the folder(s) you choose with Android's own folder picker.
 * Margin gets access to those folders only (no "all files" permission), keeps
 * a small list of titles on the device and opens each book in your reader.
 */
final class Library {
    static final String[] BOOK_EXT = {"epub", "pdf", "mobi", "azw3", "azw", "djvu", "fb2", "cbz",
            "cbr", "txt", "md", "docx", "doc", "rtf", "kepub", "chm", "htm", "html", "odt"};
    private static final int MAX_FILES = 5000, MAX_DEPTH = 6;

    private Library() {}

    static List<Uri> folders(Context c) {
        List<Uri> out = new ArrayList<>();
        for (UriPermission p : c.getContentResolver().getPersistedUriPermissions()) {
            if (p.isReadPermission() && DocumentsContract.isTreeUri(p.getUri())) out.add(p.getUri());
        }
        return out;
    }

    /** True when there is somewhere to look for books (or sample data in debug builds). */
    static boolean hasFolders(Context c) {
        return !folders(c).isEmpty() || (BuildConfig.DEBUG && Store.prefs(c).getBoolean("demoLibrary", false));
    }

    static Intent pickFolderIntent() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        return i;
    }

    static void keepFolder(Context c, Uri tree) {
        c.getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    static void forgetFolder(Context c, Uri tree) {
        try {
            c.getContentResolver().releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {}
    }

    static String folderName(Uri tree) {
        String id = DocumentsContract.getTreeDocumentId(tree);
        int colon = id.indexOf(':');
        String path = colon >= 0 ? id.substring(colon + 1) : id;
        if (path.isEmpty()) return "Device storage";
        return path;
    }

    static String ext(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    static boolean isBook(String name) {
        String e = ext(name);
        for (String b : BOOK_EXT) if (b.equals(e)) return true;
        return false;
    }

    /** "Thinking_Fast-and Slow.epub" → "Thinking Fast and Slow". */
    static String title(String name) {
        int dot = name.lastIndexOf('.');
        String t = dot > 0 ? name.substring(0, dot) : name;
        t = t.replace('_', ' ').replaceAll("\\s+", " ").trim();
        return t.isEmpty() ? name : t;
    }

    /** Walks the chosen folders. Slow on big libraries: call it off the main thread. */
    static List<JSONObject> scan(Context c) {
        ContentResolver cr = c.getContentResolver();
        List<JSONObject> out = new ArrayList<>();
        String[] cols = {DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_SIZE};
        for (Uri tree : folders(c)) {
            ArrayDeque<Object[]> todo = new ArrayDeque<>();
            todo.add(new Object[]{DocumentsContract.getTreeDocumentId(tree), 0, ""});
            while (!todo.isEmpty() && out.size() < MAX_FILES) {
                Object[] cur = todo.poll();
                String docId = (String) cur[0];
                int depth = (Integer) cur[1];
                String folder = (String) cur[2];
                Uri kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
                try (Cursor q = cr.query(kids, cols, null, null, null)) {
                    if (q == null) continue;
                    while (q.moveToNext()) {
                        String id = q.getString(0), name = q.getString(1), mime = q.getString(2);
                        if (name == null || name.startsWith(".")) continue;
                        if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                            if (depth < MAX_DEPTH) todo.add(new Object[]{id, depth + 1, name});
                        } else if (isBook(name)) {
                            JSONObject o = new JSONObject();
                            o.put("uri", DocumentsContract.buildDocumentUriUsingTree(tree, id).toString());
                            o.put("name", name);
                            o.put("title", title(name));
                            o.put("ext", ext(name));
                            o.put("mime", mime == null ? "" : mime);
                            o.put("folder", folder);
                            o.put("modified", q.isNull(3) ? 0 : q.getLong(3));
                            o.put("size", q.isNull(4) ? 0 : q.getLong(4));
                            out.add(o);
                        }
                    }
                } catch (SecurityException | IllegalArgumentException | JSONException e) {
                    // Folder gone or access revoked: skip it.
                }
            }
        }
        JSONArray a = new JSONArray();
        for (JSONObject o : out) a.put(o);
        Store.write(c, Store.LIBRARY, a);
        Store.prefs(c).edit().putLong("libraryScanned", System.currentTimeMillis()).apply();
        return out;
    }

    static List<JSONObject> cached(Context c) { return Store.list(c, Store.LIBRARY); }

    static void sort(List<JSONObject> books, String by, Context c) {
        if ("title".equals(by)) {
            Collections.sort(books, (a, b) -> a.optString("title").compareToIgnoreCase(b.optString("title")));
        } else if ("added".equals(by)) {
            Collections.sort(books, (a, b) -> Long.compare(b.optLong("modified"), a.optLong("modified")));
        } else {
            // Recently opened in Margin first, then newest files.
            List<JSONObject> recent = Store.list(c, Store.RECENT);
            final java.util.Map<String, Long> opened = new java.util.HashMap<>();
            for (JSONObject r : recent) opened.put(r.optString("uri"), r.optLong("ts"));
            Collections.sort(books, (a, b) -> {
                long ta = opened.containsKey(a.optString("uri")) ? opened.get(a.optString("uri")) : 0;
                long tb = opened.containsKey(b.optString("uri")) ? opened.get(b.optString("uri")) : 0;
                if (ta != tb) return Long.compare(tb, ta);
                return Long.compare(b.optLong("modified"), a.optLong("modified"));
            });
        }
    }

    static String mimeFor(String ext, String given) {
        if (given != null && !given.isEmpty() && !"application/octet-stream".equals(given)) return given;
        String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        if (m != null) return m;
        switch (ext) {
            case "epub": case "kepub": return "application/epub+zip";
            case "mobi": case "azw": case "azw3": return "application/x-mobipocket-ebook";
            case "djvu": return "image/vnd.djvu";
            case "fb2": return "application/x-fictionbook+xml";
            case "cbz": return "application/vnd.comicbook+zip";
            case "cbr": return "application/vnd.comicbook-rar";
            default: return "application/octet-stream";
        }
    }

    /** Opens a book in your reader app (or asks which app), and remembers it. */
    static void open(Activity a, String uri, String title, String ext, String mime) {
        Uri u = Uri.parse(uri);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(u, mimeFor(ext, mime));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        android.content.ComponentName cn = readerFor(a, i);
        if (cn != null) {
            launch(a, new Intent(i).setComponent(cn), uri, title, ext);
            return;
        }
        java.util.List<android.content.pm.ResolveInfo> hs = handlers(a, i);
        if (hs.isEmpty()) {
            Toast.makeText(a, "No app here can open ." + ext + " files", Toast.LENGTH_LONG).show();
            return;
        }
        // Several readers and none of them known: ask once, then always use that one.
        android.content.pm.PackageManager pm = a.getPackageManager();
        String[] names = new String[hs.size()];
        for (int k = 0; k < names.length; k++) names[k] = hs.get(k).loadLabel(pm).toString();
        new Ui(a).dialog().setTitle("Read books with")
                .setItems(names, (d, w) -> {
                    android.content.pm.ActivityInfo ai = hs.get(w).activityInfo;
                    Apps.setRole(a, Apps.READER, ai.packageName);
                    Apps.clearCache();
                    launch(a, new Intent(i).setComponent(new android.content.ComponentName(ai.packageName, ai.name)), uri, title, ext);
                })
                .setNegativeButton("Cancel", null).show();
    }

    /** Apps (not Margin) that can open this book. */
    private static java.util.List<android.content.pm.ResolveInfo> handlers(Activity a, Intent i) {
        java.util.List<android.content.pm.ResolveInfo> out = new java.util.ArrayList<>();
        for (android.content.pm.ResolveInfo r : a.getPackageManager().queryIntentActivities(i, 0)) {
            if (r.activityInfo != null && !a.getPackageName().equals(r.activityInfo.packageName)) out.add(r);
        }
        return out;
    }

    /**
     * The reader to open this book in, without asking: the one you chose, else Boox's
     * NeoReader (any Onyx app that reads it), else a known reader, else the only one there is.
     */
    private static android.content.ComponentName readerFor(Activity a, Intent i) {
        java.util.List<android.content.pm.ResolveInfo> hs = handlers(a, i);
        // Only a reader you picked yourself comes before Boox's own.
        String chosen = Store.prefs(a).getString("role_" + Apps.READER, null);
        if (chosen != null && chosen.contains("/")) chosen = chosen.substring(0, chosen.indexOf('/'));
        if (chosen != null) {
            for (android.content.pm.ResolveInfo r : hs) {
                if (r.activityInfo.packageName.equals(chosen)) return new android.content.ComponentName(chosen, r.activityInfo.name);
            }
        }
        for (String p : Apps.candidates(Apps.READER)) {
            if (!p.startsWith("com.onyx")) continue;
            for (android.content.pm.ResolveInfo r : hs) {
                if (r.activityInfo.packageName.equals(p)) return new android.content.ComponentName(p, r.activityInfo.name);
            }
        }
        for (android.content.pm.ResolveInfo r : hs) {
            if (r.activityInfo.packageName.startsWith("com.onyx")) {
                return new android.content.ComponentName(r.activityInfo.packageName, r.activityInfo.name);
            }
        }
        for (String p : Apps.candidates(Apps.READER)) {
            for (android.content.pm.ResolveInfo r : hs) {
                if (r.activityInfo.packageName.equals(p)) return new android.content.ComponentName(p, r.activityInfo.name);
            }
        }
        if (hs.size() == 1) return new android.content.ComponentName(hs.get(0).activityInfo.packageName, hs.get(0).activityInfo.name);
        if (chosen != null) {
            // The chosen reader may not say it opens this type; try it anyway.
            Intent direct = new Intent(i).setPackage(chosen);
            android.content.pm.ResolveInfo r = a.getPackageManager().resolveActivity(direct, 0);
            if (r != null && r.activityInfo != null) return new android.content.ComponentName(chosen, r.activityInfo.name);
        }
        return null;
    }

    private static void launch(Activity a, Intent i, String uri, String title, String ext) {
        try {
            a.startActivity(i);
            a.overridePendingTransition(0, 0);
            Store.addRecent(a, uri, title, ext);
        } catch (ActivityNotFoundException | SecurityException e) {
            try {
                a.startActivity(Intent.createChooser(new Intent(i).setComponent(null), "Open with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                Store.addRecent(a, uri, title, ext);
            } catch (ActivityNotFoundException e2) {
                Toast.makeText(a, "No app here can open ." + ext + " files", Toast.LENGTH_LONG).show();
            }
        }
    }
}
