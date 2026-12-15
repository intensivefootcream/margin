package app.margin;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Handwriting on Home: a pad to write on with the pen, and a view that shows
 * what you wrote. Ink is kept as strokes ("x,y x,y;x,y …" in dp), so it stays
 * sharp at any size and takes a few hundred bytes.
 */
final class Ink {
    private Ink() {}

    static boolean has(String s) { return s != null && s.indexOf(',') > 0; }

    /** True when the tablet has a pen (Boox, Galaxy Tab, any stylus digitiser). */
    static boolean penPresent() {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d != null && d.supportsSource(InputDevice.SOURCE_STYLUS)) return true;
        }
        return false;
    }

    /** Write by hand unless the user chose typing (default: by hand when there's a pen). */
    static boolean byHand(Context c) {
        return Store.prefs(c).getBoolean("handInput", penPresent());
    }

    static void setByHand(Context c, boolean on) {
        Store.prefs(c).edit().putBoolean("handInput", on).apply();
    }

    static List<float[]> parse(String s) { return parse(s, null); }

    /** Strokes, and (when styles isn't null) each stroke's pen style from Pens. */
    static List<float[]> parse(String s, List<Integer> styles) {
        List<float[]> out = new ArrayList<>();
        if (!has(s)) return out;
        for (String stroke : s.split(";")) {
            String[] pts = stroke.trim().split(" ");
            float[] f = new float[pts.length * 2];
            int n = 0, style = 0;
            for (String p : pts) {
                if (p.startsWith("@")) {
                    try { style = Integer.parseInt(p.substring(1)); } catch (NumberFormatException ignored) {}
                    continue;
                }
                int comma = p.indexOf(',');
                if (comma <= 0) continue;
                try {
                    f[n++] = Float.parseFloat(p.substring(0, comma));
                    f[n++] = Float.parseFloat(p.substring(comma + 1));
                } catch (NumberFormatException e) {
                    n = n - (n % 2);
                }
            }
            if (n >= 2) {
                float[] g = new float[n];
                System.arraycopy(f, 0, g, 0, n);
                out.add(g);
                if (styles != null) styles.add(style);
            }
        }
        return out;
    }

    /** The style token written in front of a stroke's points ("" for the plain pen). */
    static String styleToken(int style) { return style == 0 ? "" : "@" + style + " "; }

    private static RectF bounds(List<float[]> strokes) {
        RectF r = null;
        for (float[] s : strokes) {
            for (int i = 0; i + 1 < s.length; i += 2) {
                if (r == null) r = new RectF(s[i], s[i + 1], s[i], s[i + 1]);
                else r.union(s[i], s[i + 1]);
            }
        }
        return r == null ? new RectF() : r;
    }

    private static Path path(float[] s) {
        Path p = new Path();
        p.moveTo(s[0], s[1]);
        if (s.length == 2) p.lineTo(s[0] + 0.1f, s[1] + 0.1f);
        for (int i = 2; i + 1 < s.length; i += 2) {
            float mx = (s[i - 2] + s[i]) / 2, my = (s[i - 1] + s[i + 1]) / 2;
            p.quadTo(s[i - 2], s[i - 1], mx, my);
        }
        if (s.length >= 4) p.lineTo(s[s.length - 2], s[s.length - 1]);
        return p;
    }

    static Paint pen(Ui ui, int color, float widthDp) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(ui.dp(widthDp));
        p.setColor(color);
        return p;
    }

    /** Draws handwriting black on white, for the AI to read. */
    static android.graphics.Bitmap render(String ink, int heightPx) {
        List<float[]> strokes = parse(ink);
        RectF b = bounds(strokes);
        float pad = heightPx * 0.15f;
        float s = (heightPx - 2 * pad) / Math.max(1, b.height());
        int w = (int) Math.min(4000, b.width() * s + 2 * pad);
        android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(Math.max(8, w), heightPx,
                android.graphics.Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        c.drawColor(0xFFFFFFFF);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(0xFF000000);
        p.setStrokeWidth(Math.max(2f, heightPx / 40f) / s);
        c.translate(pad, pad);
        c.scale(s, s);
        c.translate(-b.left, -b.top);
        for (float[] st : strokes) c.drawPath(path(st), p);
        return bm;
    }

    static String jpeg64(android.graphics.Bitmap bm) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, out);
        return android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP);
    }

    static Path pathOf(float[] s) { return path(s); }

    /** Shows saved handwriting, scaled to the view's height, left-aligned. */
    static final class Show extends View {
        private final Ui ui;
        private List<float[]> strokes = new ArrayList<>();
        private final List<Integer> styles = new ArrayList<>();
        private RectF box = new RectF();
        private final Paint pen;
        private int color;
        private boolean struck;

        Show(Context c, Ui ui) {
            super(c);
            this.ui = ui;
            pen = pen(ui, ui.fg, 1.6f);
        }

        void set(String ink, int color, boolean struck) {
            styles.clear();
            strokes = parse(ink, styles);
            box = bounds(strokes);
            this.color = color;
            pen.setColor(color);
            this.struck = struck;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            if (strokes.isEmpty()) return;
            float pad = ui.dp(3);
            float w = getWidth() - 2 * pad, h = getHeight() - 2 * pad;
            float bw = Math.max(1, box.width()), bh = Math.max(1, box.height());
            // Same size as you wrote it (in dp), shrunk only when it doesn't fit.
            float s = Math.min(ui.dp(1), Math.min(w / bw, h / bh));
            if (s <= 0) return;
            c.save();
            c.translate(pad, pad + (h - bh * s) / 2);
            c.scale(s, s);
            c.translate(-box.left, -box.top);
            float keep = pen.getStrokeWidth();
            pen.setStrokeWidth(keep / s);
            for (int i = 0; i < strokes.size(); i++) {
                int st = styles.get(i);
                // A struck-through (done) task is all one quiet colour; otherwise each stroke keeps its own.
                pen.setColor(struck || Pens.color(st) == 0 ? color : Pens.colorValue(ui, Pens.color(st)));
                c.drawPath(path(strokes.get(i)), pen);
            }
            pen.setColor(color);
            if (struck) {
                float y = box.centerY();
                c.drawLine(box.left - 2, y, box.right + 2, y, pen);
            }
            pen.setStrokeWidth(keep);
            c.restore();
        }
    }

    /**
     * A sheet to write on. Only the pen writes: fingers and palms are ignored.
     * (On a device without a pen, a finger writes, so the pad still works.)
     */
    static final class Pad extends View {
        private final Ui ui;
        private final List<float[]> strokes = new ArrayList<>(); // in px
        private final List<Integer> styles = new ArrayList<>();
        private final List<Float> cur = new ArrayList<>();
        private final Paint pen, rule;
        private final List<Object[]> undo = new ArrayList<>(); // {"add"|"del", index, stroke, style}
        private int style;
        private boolean erasing;
        /** Called after each stroke written or erased, so the pen row can update. */
        Runnable changed;
        private Path live;
        private boolean penSeen = penPresent();

        Pad(Context c, Ui ui, String existing) {
            super(c);
            this.ui = ui;
            pen = pen(ui, ui.fg, 2.2f);
            rule = new Paint();
            rule.setColor(ui.muted);
            rule.setStrokeWidth(Math.max(1, ui.dp(0.7f)));
            setBackground(ui.box(ui.line, 1, ui.bg, 10));
            style = Pens.pen(c) & 0xFF;
            float d = ui.dp(1);
            for (float[] s : parse(existing, styles)) {
                float[] px = new float[s.length];
                for (int i = 0; i < s.length; i++) px[i] = s[i] * d + ui.dp(i % 2 == 0 ? 14 : 8);
                strokes.add(px);
            }
        }

        boolean isEmpty() { return strokes.isEmpty(); }

        void setErasing(boolean on) { erasing = on; }
        boolean erasing() { return erasing; }
        boolean canUndo() { return !undo.isEmpty(); }

        /** Takes back the last stroke written or erased (or the last Clear). */
        boolean undo() {
            if (undo.isEmpty()) return false;
            Object[] u = undo.remove(undo.size() - 1);
            int i = (Integer) u[1];
            if ("add".equals(u[0])) {
                if (i < strokes.size()) { strokes.remove(i); styles.remove(i); }
            } else {
                i = Math.min(strokes.size(), i);
                strokes.add(i, (float[]) u[2]);
                styles.add(i, (Integer) u[3]);
            }
            invalidate();
            return true;
        }

        void clear() {
            for (int i = strokes.size() - 1; i >= 0; i--) undo.add(new Object[]{"del", i, strokes.get(i), styles.get(i)});
            strokes.clear();
            styles.clear();
            live = null;
            invalidate();
        }

        /** The strokes in dp, moved to start at 0,0. */
        String encode() {
            if (strokes.isEmpty()) return "";
            RectF b = bounds(strokes);
            float d = ui.dp(1);
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < strokes.size(); k++) {
                float[] s = strokes.get(k);
                if (sb.length() > 0) sb.append(';');
                sb.append(styleToken(styles.get(k)));
                int lx = Integer.MIN_VALUE, ly = Integer.MIN_VALUE;
                boolean first = true;
                for (int i = 0; i + 1 < s.length; i += 2) {
                    int x = Math.round((s[i] - b.left) / d), y = Math.round((s[i + 1] - b.top) / d);
                    if (x == lx && y == ly) continue;
                    if (!first) sb.append(' ');
                    sb.append(x).append(',').append(y);
                    lx = x;
                    ly = y;
                    first = false;
                }
            }
            return sb.toString();
        }

        @Override
        protected void onDraw(Canvas c) {
            // One faint baseline, like a line in a notebook.
            float y = getHeight() * 0.74f;
            c.drawLine(ui.dp(14), y, getWidth() - ui.dp(14), y, rule);
            for (int i = 0; i < strokes.size(); i++) {
                pen.setColor(Pens.colorValue(ui, Pens.color(styles.get(i))));
                c.drawPath(path(strokes.get(i)), pen);
            }
            pen.setColor(Pens.colorValue(ui, Pens.color(style)));
            if (live != null) c.drawPath(live, pen);
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            Palm.saw(e);
            int tool = e.getToolType(0);
            boolean isPen = tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER;
            if (isPen) penSeen = true;
            else if (penSeen) return true; // a finger or palm: keep it, write nothing
            if (erasing || tool == MotionEvent.TOOL_TYPE_ERASER
                    || (e.getButtonState() & MotionEvent.BUTTON_STYLUS_PRIMARY) != 0) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN && getParent() != null)
                    getParent().requestDisallowInterceptTouchEvent(true);
                for (int h = 0; h < e.getHistorySize(); h++) erase(e.getHistoricalX(h), e.getHistoricalY(h));
                erase(e.getX(), e.getY());
                if (e.getActionMasked() == MotionEvent.ACTION_UP && changed != null) changed.run();
                return true;
            }
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    if (isPen) requestUnbufferedDispatch(e);
                    style = Pens.pen(getContext()) & 0xFF;
                    cur.clear();
                    add(e.getX(), e.getY());
                    live = new Path();
                    live.moveTo(e.getX(), e.getY());
                    dirty(e.getX(), e.getY(), e.getX(), e.getY());
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    int n = cur.size();
                    float x0 = n >= 2 ? cur.get(n - 2) : e.getX(), y0 = n >= 2 ? cur.get(n - 1) : e.getY();
                    float l = Math.min(x0, e.getX()), t = Math.min(y0, e.getY()), r = Math.max(x0, e.getX()), b = Math.max(y0, e.getY());
                    for (int h = 0; h < e.getHistorySize(); h++) {
                        float hx = e.getHistoricalX(h), hy = e.getHistoricalY(h);
                        add(hx, hy);
                        l = Math.min(l, hx); t = Math.min(t, hy); r = Math.max(r, hx); b = Math.max(b, hy);
                    }
                    add(e.getX(), e.getY());
                    // Only the new bit of ink is redrawn, so e-ink doesn't flash the whole pad.
                    dirty(l, t, r, b);
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    add(e.getX(), e.getY());
                    float[] s = new float[cur.size()];
                    for (int i = 0; i < s.length; i++) s[i] = cur.get(i);
                    strokes.add(s);
                    styles.add(style);
                    undo.add(new Object[]{"add", strokes.size() - 1, s, style});
                    cur.clear();
                    live = null;
                    dirty(s);
                    if (changed != null) changed.run();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    cur.clear();
                    live = null;
                    invalidate();
                    return true;
            }
            return true;
        }

        private void add(float x, float y) {
            int n = cur.size();
            if (n >= 2 && Math.abs(cur.get(n - 2) - x) < 0.5f && Math.abs(cur.get(n - 1) - y) < 0.5f) return;
            cur.add(x);
            cur.add(y);
            if (live != null) live.lineTo(x, y);
        }

        private void dirty(float l, float t, float r, float b) {
            int pad = ui.dp(8);
            invalidate((int) l - pad, (int) t - pad, (int) r + pad, (int) b + pad);
        }

        private void dirty(float[] s) {
            RectF b = new RectF(s[0], s[1], s[0], s[1]);
            for (int i = 0; i + 1 < s.length; i += 2) b.union(s[i], s[i + 1]);
            dirty(b.left, b.top, b.right, b.bottom);
        }

        private void erase(float x, float y) {
            float r = ui.dp(10);
            for (int i = strokes.size() - 1; i >= 0; i--) {
                float[] s = strokes.get(i);
                for (int j = 0; j + 1 < s.length; j += 2) {
                    if (Math.abs(s[j] - x) < r && Math.abs(s[j + 1] - y) < r) {
                        undo.add(new Object[]{"del", i, s, styles.get(i)});
                        strokes.remove(i);
                        styles.remove(i);
                        dirty(s);
                        break;
                    }
                }
            }
        }
    }
}
