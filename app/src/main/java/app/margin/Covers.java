package app.margin;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.LruCache;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Book covers, made on the device: the cover image inside an EPUB or CBZ, or the
 * first page of a PDF. Kept as small JPEGs in the app's cache. Books without a
 * cover get a drawn paper cover instead (see CoverView).
 */
final class Covers {
    interface Got { void cover(Bitmap b); }

    static final int W = 300, H = 420;
    private static final LruCache<String, Bitmap> MEM = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private static final Set<String> NONE = new HashSet<>();
    private static final ExecutorService POOL = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Covers() {}

    static String key(String uri) { return Integer.toHexString(uri.hashCode()); }

    /** Forgets every cover, so each book's cover is read from its file again. */
    static void clear(Context c) {
        MEM.evictAll();
        synchronized (NONE) { NONE.clear(); }
        File dir = new File(c.getApplicationContext().getCacheDir(), "covers");
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    /** Find covers online for books that have none inside (off until the reader switches it on). */
    static boolean online(Context c) { return Store.prefs(c).getBoolean("coversOnline", false); }

    /** Calls back on the main thread with the cover, or never if there is none. */
    static void load(Context c, String uri, String ext, String title, Got got) {
        final String k = key(uri);
        Bitmap m = MEM.get(k);
        if (m != null) { got.cover(m); return; }
        synchronized (NONE) { if (NONE.contains(k)) return; }
        final Context app = c.getApplicationContext();
        POOL.execute(() -> {
            Bitmap fb = get(app, uri, ext, title);
            if (fb == null) return;
            MAIN.post(() -> got.cover(fb));
        });
    }

    interface Done { void done(int found, int total); }

    /** Forgets every cover and reads them all again, then says how many it found. */
    static void refresh(Context c, java.util.List<org.json.JSONObject> books, Done done) {
        final Context app = c.getApplicationContext();
        POOL.execute(() -> {
            clear(app);
            int found = 0;
            for (org.json.JSONObject b : books) {
                if (get(app, b.optString("uri"), b.optString("ext"), b.optString("title")) != null) found++;
            }
            final int f = found, n = books.size();
            MAIN.post(() -> done.done(f, n));
        });
    }

    /** The cover from memory, the cache, the book's file or (when allowed) online. Runs on POOL. */
    private static Bitmap get(Context app, String uri, String ext, String title) {
        String k = key(uri);
        Bitmap m = MEM.get(k);
        if (m != null) return m;
        synchronized (NONE) { if (NONE.contains(k)) return null; }
        Bitmap b = null;
        File dir = new File(app.getCacheDir(), "covers");
        File f = new File(dir, k + ".jpg");
        File none = new File(dir, k + ".none");      // nothing inside the file
        File noneWeb = new File(dir, k + ".noweb");  // nothing online either
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        if (f.exists()) b = BitmapFactory.decodeFile(f.getPath());
        if (b == null && !none.exists()) {
            try { b = make(app, Uri.parse(uri), ext); } catch (Throwable ignored) {}
            if (b == null) touch(none);
            else save(b, f);
        }
        if (b == null && online(app) && !noneWeb.exists() && title != null && !title.isEmpty()) {
            try { b = web(title); } catch (Throwable ignored) {}
            if (b == null) touch(noneWeb);
            else save(b, f);
        }
        if (b == null) {
            synchronized (NONE) { NONE.add(k); }
            return null;
        }
        MEM.put(k, b);
        return b;
    }

    private static void save(Bitmap b, File f) {
        try (FileOutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.JPEG, 85, o); }
        catch (Exception ignored) {}
    }

    private static void touch(File f) {
        try { //noinspection ResultOfMethodCallIgnored
            f.createNewFile(); } catch (Exception ignored) {}
    }

    /**
     * Open Library (a free library run by the Internet Archive): search by the title,
     * take the first match with a cover. Only the title is sent.
     */
    private static Bitmap web(String title) throws Exception {
        String q = title.replaceAll("[\\[\\](){}_.,;:!?\"]+", " ").replaceAll("\\s+", " ").trim();
        if (q.length() < 2) return null;
        String url = "https://openlibrary.org/search.json?limit=5&fields=cover_i&q=" + java.net.URLEncoder.encode(q, "UTF-8");
        String body = new String(http(url, 200_000), java.nio.charset.StandardCharsets.UTF_8);
        org.json.JSONArray docs = new org.json.JSONObject(body).optJSONArray("docs");
        for (int i = 0; docs != null && i < docs.length(); i++) {
            long id = docs.getJSONObject(i).optLong("cover_i", 0);
            if (id <= 0) continue;
            byte[] img = http("https://covers.openlibrary.org/b/id/" + id + "-M.jpg", 3_000_000);
            Bitmap b = BitmapFactory.decodeByteArray(img, 0, img.length);
            if (b != null && b.getWidth() > 20 && b.getHeight() > 20) return b;
        }
        return null;
    }

    private static byte[] http(String url, int max) throws Exception {
        java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        try {
            h.setConnectTimeout(10_000);
            h.setReadTimeout(15_000);
            h.setInstanceFollowRedirects(true);
            h.setRequestProperty("User-Agent", "Margin/" + BuildConfig.VERSION_NAME + " (e-ink launcher; book covers)");
            if (h.getResponseCode() != 200) return new byte[0];
            try (InputStream in = h.getInputStream()) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > max) return new byte[0];
                }
                return out.toByteArray();
            }
        } finally {
            h.disconnect();
        }
    }

    private static Bitmap make(Context c, Uri uri, String ext) throws Exception {
        switch (ext) {
            case "pdf": return pdf(c, uri);
            case "epub": case "kepub": case "cbz": return zip(c, uri, ext);
            default: return null;
        }
    }

    private static Bitmap pdf(Context c, Uri uri) throws Exception {
        try (ParcelFileDescriptor fd = c.getContentResolver().openFileDescriptor(uri, "r")) {
            if (fd == null) return null;
            try (PdfRenderer r = new PdfRenderer(fd)) {
                if (r.getPageCount() == 0) return null;
                try (PdfRenderer.Page p = r.openPage(0)) {
                    float s = Math.min(W / (float) p.getWidth(), H / (float) p.getHeight()) * 1.0f;
                    int w = Math.max(1, (int) (p.getWidth() * s)), h = Math.max(1, (int) (p.getHeight() * s));
                    Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    new Canvas(b).drawColor(Color.WHITE);
                    p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    return b;
                }
            }
        }
    }

    /** The files inside a zip (EPUB, CBZ), read either with random access or as a stream. */
    private interface Arc {
        java.util.List<String> names();
        long size(String name);
        InputStream open(String name) throws Exception;
    }

    /** EPUB: the cover the book names (several ways), else its first page's picture. CBZ: the first image. */
    private static Bitmap zip(Context c, Uri uri, String ext) throws Exception {
        try (ParcelFileDescriptor fd = c.getContentResolver().openFileDescriptor(uri, "r")) {
            if (fd == null) return null;
            ZipFile z = null;
            try { z = new ZipFile("/proc/self/fd/" + fd.getFd()); } catch (Exception ignored) {}
            if (z != null) {
                try (ZipFile zz = z) { return fromArc(zipArc(zz), ext); }
            }
        }
        // Some storage apps don't allow random access: read the zip as a stream instead.
        return fromArc(streamArc(c, uri), ext);
    }

    private static Bitmap fromArc(Arc a, String ext) throws Exception {
        if (a == null) return null;
        boolean cbz = "cbz".equals(ext);
        String name = cbz ? null : epubCover(a);
        if (name == null) name = guess(a, true);
        if (name == null) return null;
        return decode(a, name);
    }

    private static Arc zipArc(ZipFile z) {
        java.util.List<String> names = new java.util.ArrayList<>();
        Enumeration<? extends ZipEntry> en = z.entries();
        while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            if (!e.isDirectory()) names.add(e.getName());
        }
        return new Arc() {
            public java.util.List<String> names() { return names; }
            public long size(String n) { ZipEntry e = z.getEntry(n); return e == null ? -1 : e.getSize(); }
            public InputStream open(String n) throws Exception {
                ZipEntry e = z.getEntry(n);
                if (e == null) throw new java.io.FileNotFoundException(n);
                return z.getInputStream(e);
            }
        };
    }

    /** Reads every entry once, keeping the small text files and the images (up to 40 MB in all). */
    private static Arc streamArc(Context c, Uri uri) throws Exception {
        java.util.Map<String, byte[]> keep = new java.util.LinkedHashMap<>();
        long total = 0;
        try (InputStream raw = c.getContentResolver().openInputStream(uri);
             java.util.zip.ZipInputStream zin = new java.util.zip.ZipInputStream(new java.io.BufferedInputStream(raw))) {
            ZipEntry e;
            byte[] buf = new byte[16384];
            while ((e = zin.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                String n = e.getName().toLowerCase(Locale.ROOT);
                boolean text = n.endsWith(".xml") || n.endsWith(".opf") || n.endsWith("html") || n.endsWith(".htm");
                if (!text && !isImage(n)) continue;
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                int r;
                while ((r = zin.read(buf)) > 0) {
                    out.write(buf, 0, r);
                    if (out.size() > 8_000_000) break;
                }
                total += out.size();
                if (total > 40_000_000) break;
                keep.put(e.getName(), out.toByteArray());
            }
        }
        java.util.List<String> names = new java.util.ArrayList<>(keep.keySet());
        return new Arc() {
            public java.util.List<String> names() { return names; }
            public long size(String n) { byte[] b = keep.get(n); return b == null ? -1 : b.length; }
            public InputStream open(String n) throws Exception {
                byte[] b = keep.get(n);
                if (b == null) throw new java.io.FileNotFoundException(n);
                return new java.io.ByteArrayInputStream(b);
            }
        };
    }

    private static boolean isImage(String lower) {
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")
                || lower.endsWith(".gif") || lower.endsWith(".webp");
    }

    private static boolean has(Arc a, String name) { return name != null && a.size(name) >= 0; }

    private static String epubCover(Arc a) {
        try {
            if (!has(a, "META-INF/container.xml")) return null;
            Document cd = xml(a, "META-INF/container.xml");
            NodeList roots = cd.getElementsByTagNameNS("*", "rootfile");
            if (roots.getLength() == 0) return null;
            String opf = ((Element) roots.item(0)).getAttribute("full-path");
            if (!has(a, opf)) return null;
            String base = opf.contains("/") ? opf.substring(0, opf.lastIndexOf('/') + 1) : "";
            Document od = xml(a, opf);
            NodeList items = od.getElementsByTagNameNS("*", "item");
            String coverId = null;
            NodeList metas = od.getElementsByTagNameNS("*", "meta");
            for (int i = 0; i < metas.getLength(); i++) {
                Element m = (Element) metas.item(i);
                if ("cover".equals(m.getAttribute("name"))) coverId = m.getAttribute("content");
            }
            java.util.Map<String, String> hrefById = new java.util.HashMap<>();
            String firstImage = null;
            // 1. EPUB 3 "cover-image", or the EPUB 2 <meta name="cover"> (an id, sometimes a path).
            for (int i = 0; i < items.getLength(); i++) {
                Element it = (Element) items.item(i);
                String href = it.getAttribute("href"), id = it.getAttribute("id");
                hrefById.put(id, href);
                boolean img = it.getAttribute("media-type").startsWith("image/");
                if (img && firstImage == null) firstImage = href;
                if (img && (it.getAttribute("properties").contains("cover-image")
                        || (coverId != null && (coverId.equals(id) || coverId.equals(href))))) {
                    String r = resolve(base, href);
                    if (has(a, r)) return r;
                }
            }
            // 2. The guide's cover page, or the first page of the book: its picture.
            NodeList refs = od.getElementsByTagNameNS("*", "reference");
            for (int i = 0; i < refs.getLength(); i++) {
                Element r = (Element) refs.item(i);
                if (r.getAttribute("type").toLowerCase(Locale.ROOT).contains("cover")) {
                    String img = pageImage(a, resolve(base, r.getAttribute("href").replaceFirst("#.*$", "")));
                    if (img != null) return img;
                }
            }
            NodeList spine = od.getElementsByTagNameNS("*", "itemref");
            if (spine.getLength() > 0) {
                String first = hrefById.get(((Element) spine.item(0)).getAttribute("idref"));
                if (first != null) {
                    String img = pageImage(a, resolve(base, first));
                    if (img != null) return img;
                }
            }
            // 3. An image called "cover", then the first image the book lists.
            for (int i = 0; i < items.getLength(); i++) {
                Element it = (Element) items.item(i);
                String hint = (it.getAttribute("href") + " " + it.getAttribute("id")).toLowerCase(Locale.ROOT);
                if (it.getAttribute("media-type").startsWith("image/") && hint.contains("cover")) {
                    String r = resolve(base, it.getAttribute("href"));
                    if (has(a, r)) return r;
                }
            }
            if (firstImage != null && has(a, resolve(base, firstImage))) return resolve(base, firstImage);
        } catch (Exception ignored) {}
        return null;
    }

    private static final java.util.regex.Pattern IMG = java.util.regex.Pattern.compile(
            "(?:src|xlink:href|href)\\s*=\\s*[\"']([^\"'#]+\\.(?:jpe?g|png|gif|webp))[\"']",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    /** The first picture on a page of the book (img src or svg image href). */
    private static String pageImage(Arc a, String page) {
        if (!has(a, page)) return null;
        try (InputStream in = a.open(page)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0 && out.size() < 200_000) out.write(buf, 0, n);
            java.util.regex.Matcher m = IMG.matcher(out.toString("UTF-8"));
            String dir = page.contains("/") ? page.substring(0, page.lastIndexOf('/') + 1) : "";
            while (m.find()) {
                String r = resolve(dir, m.group(1));
                if (has(a, r)) return r;
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static String resolve(String base, String href) {
        String p = base + Uri.decode(href);
        // Normalise "a/b/../c".
        java.util.ArrayDeque<String> parts = new java.util.ArrayDeque<>();
        for (String s : p.split("/")) {
            if (s.equals("..")) { if (!parts.isEmpty()) parts.removeLast(); }
            else if (!s.isEmpty() && !s.equals(".")) parts.addLast(s);
        }
        return String.join("/", parts);
    }

    /** An image called "cover", else the first image by name (comics), else the largest one. */
    private static String guess(Arc a, boolean first) {
        String best = null, largest = null;
        long most = 0;
        java.util.List<String> images = new java.util.ArrayList<>();
        for (String name : a.names()) {
            String n = name.toLowerCase(Locale.ROOT);
            if (!isImage(n) || n.startsWith("__macosx")) continue;
            images.add(name);
            if (best == null && n.contains("cover")) best = name;
            long sz = a.size(name);
            if (sz > most) { most = sz; largest = name; }
        }
        if (best != null) return best;
        if (images.isEmpty()) return null;
        java.util.Collections.sort(images);
        return first ? images.get(0) : largest;
    }

    private static Document xml(Arc a, String name) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        try { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); } catch (Exception ignored) {}
        try (InputStream in = a.open(name)) { return f.newDocumentBuilder().parse(in); }
    }

    private static Bitmap decode(Arc a, String name) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = a.open(name)) { BitmapFactory.decodeStream(in, null, o); }
        if (o.outWidth <= 0) return null;
        int sample = 1;
        while (o.outWidth / (sample * 2) >= W && o.outHeight / (sample * 2) >= H) sample *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = sample;
        Bitmap b;
        try (InputStream in = a.open(name)) { b = BitmapFactory.decodeStream(in, null, d); }
        if (b == null) return null;
        float s = Math.min(1f, Math.max(W / (float) b.getWidth(), H / (float) b.getHeight()));
        if (s < 1f) {
            Bitmap r = Bitmap.createScaledBitmap(b, Math.max(1, (int) (b.getWidth() * s)), Math.max(1, (int) (b.getHeight() * s)), true);
            if (r != b) b.recycle();
            b = r;
        }
        return b;
    }
}
