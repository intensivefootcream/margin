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

    /** Calls back on the main thread with the cover, or never if there is none. */
    static void load(Context c, String uri, String ext, Got got) {
        final String k = key(uri);
        Bitmap m = MEM.get(k);
        if (m != null) { got.cover(m); return; }
        synchronized (NONE) { if (NONE.contains(k)) return; }
        final Context app = c.getApplicationContext();
        POOL.execute(() -> {
            Bitmap b = null;
            File f = new File(app.getCacheDir(), "covers/" + k + ".jpg");
            File none = new File(app.getCacheDir(), "covers/" + k + ".none");
            if (f.exists()) b = BitmapFactory.decodeFile(f.getPath());
            else if (!none.exists()) {
                try { b = make(app, Uri.parse(uri), ext); } catch (Throwable ignored) {}
                //noinspection ResultOfMethodCallIgnored
                f.getParentFile().mkdirs();
                try {
                    if (b != null) {
                        try (FileOutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.JPEG, 85, o); }
                    } else {
                        //noinspection ResultOfMethodCallIgnored
                        none.createNewFile();
                    }
                } catch (Exception ignored) {}
            }
            final Bitmap fb = b;
            if (fb == null) {
                synchronized (NONE) { NONE.add(k); }
                return;
            }
            MEM.put(k, fb);
            MAIN.post(() -> got.cover(fb));
        });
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

    /** EPUB: the cover named in the book's package file. CBZ: the first image. */
    private static Bitmap zip(Context c, Uri uri, String ext) throws Exception {
        try (ParcelFileDescriptor fd = c.getContentResolver().openFileDescriptor(uri, "r")) {
            if (fd == null) return null;
            try (ZipFile z = new ZipFile("/proc/self/fd/" + fd.getFd())) {
                String name = null;
                if (!"cbz".equals(ext)) name = epubCover(z);
                if (name == null) name = guess(z, "cbz".equals(ext));
                if (name == null) return null;
                ZipEntry e = z.getEntry(name);
                if (e == null) return null;
                return decode(z, e);
            }
        }
    }

    private static String epubCover(ZipFile z) {
        try {
            ZipEntry ce = z.getEntry("META-INF/container.xml");
            if (ce == null) return null;
            Document cd = xml(z, ce);
            NodeList roots = cd.getElementsByTagNameNS("*", "rootfile");
            if (roots.getLength() == 0) return null;
            String opf = ((Element) roots.item(0)).getAttribute("full-path");
            ZipEntry oe = z.getEntry(opf);
            if (oe == null) return null;
            String base = opf.contains("/") ? opf.substring(0, opf.lastIndexOf('/') + 1) : "";
            Document od = xml(z, oe);
            NodeList items = od.getElementsByTagNameNS("*", "item");
            String coverId = null;
            NodeList metas = od.getElementsByTagNameNS("*", "meta");
            for (int i = 0; i < metas.getLength(); i++) {
                Element m = (Element) metas.item(i);
                if ("cover".equals(m.getAttribute("name"))) coverId = m.getAttribute("content");
            }
            for (int i = 0; i < items.getLength(); i++) {
                Element it = (Element) items.item(i);
                boolean img = it.getAttribute("media-type").startsWith("image/");
                if (img && (it.getAttribute("properties").contains("cover-image")
                        || (coverId != null && coverId.equals(it.getAttribute("id"))))) {
                    return resolve(base, it.getAttribute("href"));
                }
            }
            for (int i = 0; i < items.getLength(); i++) {
                Element it = (Element) items.item(i);
                if (it.getAttribute("media-type").startsWith("image/")
                        && it.getAttribute("href").toLowerCase(Locale.ROOT).contains("cover")) {
                    return resolve(base, it.getAttribute("href"));
                }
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

    private static String guess(ZipFile z, boolean first) {
        String best = null;
        Enumeration<? extends ZipEntry> en = z.entries();
        java.util.List<String> images = new java.util.ArrayList<>();
        while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            String n = e.getName().toLowerCase(Locale.ROOT);
            if (e.isDirectory() || !(n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png"))) continue;
            images.add(e.getName());
            if (best == null && n.contains("cover")) best = e.getName();
        }
        if (best != null) return best;
        if (images.isEmpty()) return null;
        java.util.Collections.sort(images);
        return first ? images.get(0) : null;
    }

    private static Document xml(ZipFile z, ZipEntry e) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        try { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); } catch (Exception ignored) {}
        try (InputStream in = z.getInputStream(e)) { return f.newDocumentBuilder().parse(in); }
    }

    private static Bitmap decode(ZipFile z, ZipEntry e) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = z.getInputStream(e)) { BitmapFactory.decodeStream(in, null, o); }
        if (o.outWidth <= 0) return null;
        int sample = 1;
        while (o.outWidth / (sample * 2) >= W && o.outHeight / (sample * 2) >= H) sample *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = sample;
        Bitmap b;
        try (InputStream in = z.getInputStream(e)) { b = BitmapFactory.decodeStream(in, null, d); }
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
