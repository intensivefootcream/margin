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

    static List<float[]> parse(String s) {
        List<float[]> out = new ArrayList<>();
        if (!has(s)) return out;
        for (String stroke : s.split(";")) {
            String[] pts = stroke.trim().split(" ");
            float[] f = new float[pts.length * 2];
            int n = 0;
            for (String p : pts) {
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
            }
        }
        return out;
    }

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
        private RectF box = new RectF();
        private final Paint pen;
        private boolean struck;

        Show(Context c, Ui ui) {
            super(c);
            this.ui = ui;
            pen = pen(ui, ui.fg, 1.6f);
        }

        void set(String ink, int color, boolean struck) {
            strokes = parse(ink);
            box = bounds(strokes);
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
            for (float[] st : strokes) c.drawPath(path(st), pen);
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
        private final List<Float> cur = new ArrayList<>();
        private final Paint pen, rule;
        private Path live;
        private boolean penSeen = penPresent();

        Pad(Context c, Ui ui, String existing) {
            super(c);
            this.ui = ui;
            pen = pen(ui, ui.fg, 2.2f);
            rule = new Paint();
            rule.setColor(ui.muted);
            rule.setStrokeWidth(Math.max(1, ui.dp(0.7f)));
            setBackground(ui.box(ui.muted, 1, ui.bg, 10));
            float d = ui.dp(1);
            for (float[] s : parse(existing)) {
                float[] px = new float[s.length];
                for (int i = 0; i < s.length; i++) px[i] = s[i] * d + ui.dp(i % 2 == 0 ? 14 : 8);
                strokes.add(px);
            }
        }

        boolean isEmpty() { return strokes.isEmpty(); }

        void clear() {
            strokes.clear();
            live = null;
            invalidate();
        }

        /** The strokes in dp, moved to start at 0,0. */
        String encode() {
            if (strokes.isEmpty()) return "";
            RectF b = bounds(strokes);
            float d = ui.dp(1);
            StringBuilder sb = new StringBuilder();
            for (float[] s : strokes) {
                if (sb.length() > 0) sb.append(';');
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
            for (float[] s : strokes) c.drawPath(path(s), pen);
            if (live != null) c.drawPath(live, pen);
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int tool = e.getToolType(0);
            boolean isPen = tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER;
            if (isPen) penSeen = true;
            else if (penSeen) return false;
            if (tool == MotionEvent.TOOL_TYPE_ERASER
                    || (e.getButtonState() & MotionEvent.BUTTON_STYLUS_PRIMARY) != 0) {
                erase(e.getX(), e.getY());
                return true;
            }
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    cur.clear();
                    add(e.getX(), e.getY());
                    live = new Path();
                    live.moveTo(e.getX(), e.getY());
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    for (int h = 0; h < e.getHistorySize(); h++) add(e.getHistoricalX(h), e.getHistoricalY(h));
                    add(e.getX(), e.getY());
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                    add(e.getX(), e.getY());
                    float[] s = new float[cur.size()];
                    for (int i = 0; i < s.length; i++) s[i] = cur.get(i);
                    strokes.add(s);
                    cur.clear();
                    live = null;
                    invalidate();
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

        private void erase(float x, float y) {
            float r = ui.dp(10);
            for (int i = strokes.size() - 1; i >= 0; i--) {
                float[] s = strokes.get(i);
                for (int j = 0; j + 1 < s.length; j += 2) {
                    if (Math.abs(s[j] - x) < r && Math.abs(s[j + 1] - y) < r) {
                        strokes.remove(i);
                        invalidate();
                        break;
                    }
                }
            }
        }
    }
}
