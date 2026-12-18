package app.margin;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Journal pages written with the pen. Strokes are kept in page units (the page is
 * 1000 units wide), so a page looks the same in portrait, landscape or a DeX window.
 * Page 1 carries a journaling template; the pages after it are lined or dotted.
 */
final class PenJournal {
    private PenJournal() {}

    static final String[] TEMPLATES = {"gratitude", "reflection", "morning", "daily", "lined", "dots"};

    static String name(String t) {
        switch (t) {
            case "gratitude": return "Five-minute gratitude";
            case "reflection": return "Evening reflection";
            case "morning": return "Morning pages";
            case "daily": return "Daily log";
            case "dots": return "Dot grid";
            default: return "Lined";
        }
    }

    static String about(String t) {
        switch (t) {
            case "gratitude": return "The well-known morning and evening format: three thanks, what would make today great, three good things, what could be better.";
            case "reflection": return "What went well, what you learned, what's on your mind, tomorrow's one thing.";
            case "morning": return "Three pages of longhand, first thing, whatever comes. No rereading.";
            case "daily": return "Rapid logging on a dot grid: tasks, events and notes as short bullets.";
            case "dots": return "A quiet dot grid.";
            default: return "Plain lines.";
        }
    }

    static String template(Context c) { return Store.prefs(c).getString("journalTemplate", "gratitude"); }

    /** Pen journaling unless the person chose typing (default: pen when there is one). */
    static boolean byPen(Context c) { return Store.prefs(c).getBoolean("journalPen", Ink.penPresent()); }

    /** The prompts of a template, for the AI to keep the answers in order. */
    static String prompts(String t) {
        StringBuilder sb = new StringBuilder();
        for (Object[] b : blocks(t)) if (b[0] instanceof String && !((String) b[0]).isEmpty()) sb.append("- ").append(b[0]).append("\n");
        return sb.toString();
    }

    /** {prompt text, number of writing lines, isHeading}. */
    private static Object[][] blocks(String t) {
        switch (t) {
            case "gratitude": return new Object[][]{
                    {"Morning", 0, true},
                    {"I am grateful for…", 3, false},
                    {"What would make today great?", 3, false},
                    {"One kind thing I'll tell myself today", 1, false},
                    {"Evening", 0, true},
                    {"Three good things that happened today", 3, false},
                    {"How could today have been even better?", 2, false}};
            case "reflection": return new Object[][]{
                    {"What went well", 3, false},
                    {"What I learned", 3, false},
                    {"What's on my mind", 4, false},
                    {"Tomorrow's one thing", 1, false}};
            case "morning": return new Object[][]{
                    {"Morning pages: three pages, whatever comes, no rereading", 0, false}};
            case "daily": return new Object[][]{
                    {"•  task      ×  done      ○  event      –  note", 0, false}};
            default: return new Object[0][];
        }
    }

    /** Pages a template starts with: one per heading (the gratitude journal has a morning and an evening page). */
    static int sections(String t) {
        int n = 0;
        for (Object[] b : blocks(t)) if ((Boolean) b[2]) n++;
        return Math.max(1, n);
    }

    /** The blocks drawn on one page: the page's own section, nothing after the template's pages. */
    private static java.util.List<Object[]> blocksFor(String t, int page) {
        java.util.List<Object[]> out = new java.util.ArrayList<>();
        int section = -1;
        boolean heads = sections(t) > 1;
        for (Object[] b : blocks(t)) {
            if ((Boolean) b[2]) section++;
            if (!heads ? page == 0 : section == page) out.add(b);
        }
        return out;
    }

    static boolean dotted(String t, int page) {
        return "dots".equals(t) || "daily".equals(t);
    }

    // ---- the page ----------------------------------------------------------

    static final class Page extends View {
        interface Listener { void changed(); void swipe(int dir); }

        static final int PEN = 0, MARKER = 1, ERASER = 2;

        private final Ui ui;
        private final List<float[]> strokes = new ArrayList<>(); // page units
        private final List<Integer> styles = new ArrayList<>();  // Pens style per stroke
        private final List<Object[]> undo = new ArrayList<>();   // {"add"|"del", index, stroke, style}
        private final List<Object[]> redo = new ArrayList<>();
        private final List<Float> cur = new ArrayList<>();
        private final Paint pen, faint, dot;
        private final TextPaint prompt, head;
        private String template = "lined";
        private int pageIndex;
        private String date = "";
        private int tool = PEN, curStyle;
        private boolean penSeen = Ink.penPresent();
        private float downX, downY;
        private Listener listener;
        /** The page and its finished strokes, drawn once; the pen only adds the stroke in progress on top. */
        private Bitmap cache;
        private boolean cacheOk;

        Page(Context c, Ui ui) {
            super(c);
            this.ui = ui;
            pen = Ink.pen(ui, ui.fg, 2.2f);
            faint = new Paint(Paint.ANTI_ALIAS_FLAG);
            faint.setColor(ui.faint);
            dot = new Paint(Paint.ANTI_ALIAS_FLAG);
            dot.setColor(ui.mono ? ui.fg : ui.coverLine);
            prompt = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            prompt.setTypeface(ui.serifItalic);
            prompt.setColor(ui.muted);
            head = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            head.setTypeface(ui.sansBold);
            head.setColor(ui.accent);
            head.setLetterSpacing(0.14f);
            setBackgroundColor(ui.bg);
        }

        void setListener(Listener l) { listener = l; }

        void set(String template, int page, String date, String ink) {
            this.template = template;
            this.pageIndex = page;
            this.date = date;
            strokes.clear();
            styles.clear();
            undo.clear();
            redo.clear();
            strokes.addAll(Ink.parse(ink, styles));
            cacheOk = false;
            invalidate();
        }

        void setTool(int t) { tool = t; }
        int tool() { return tool; }
        boolean isEmpty() { return strokes.isEmpty(); }
        boolean canUndo() { return !undo.isEmpty(); }
        boolean canRedo() { return !redo.isEmpty(); }

        void clear() {
            for (int i = strokes.size() - 1; i >= 0; i--) undo.add(new Object[]{"del", i, strokes.get(i), styles.get(i)});
            strokes.clear();
            styles.clear();
            redo.clear();
            changedAll();
        }

        boolean undo() { return step(undo, redo); }
        boolean redo() { return step(redo, undo); }

        /** Takes one change off from, reverses it, and records it on to. */
        private boolean step(List<Object[]> from, List<Object[]> to) {
            if (from.isEmpty()) return false;
            Object[] u = from.remove(from.size() - 1);
            int i = (Integer) u[1];
            if ("add".equals(u[0])) {
                if (i < strokes.size()) { strokes.remove(i); styles.remove(i); }
                to.add(new Object[]{"del", i, u[2], u[3]});
            } else {
                i = Math.min(strokes.size(), i);
                strokes.add(i, (float[]) u[2]);
                styles.add(i, (Integer) u[3]);
                to.add(new Object[]{"add", i, u[2], u[3]});
            }
            cacheOk = false;
            dirty((float[]) u[2], (Integer) u[3]);
            if (listener != null) listener.changed();
            return true;
        }

        private void changedAll() {
            cacheOk = false;
            invalidate();
            if (listener != null) listener.changed();
        }

        /** Strokes as "@style x,y x,y;…" in page units. */
        String encode() {
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < strokes.size(); k++) {
                float[] s = strokes.get(k);
                if (sb.length() > 0) sb.append(';');
                sb.append(Ink.styleToken(styles.get(k)));
                for (int i = 0; i + 1 < s.length; i += 2) {
                    if (i > 0) sb.append(' ');
                    sb.append(Math.round(s[i])).append(',').append(Math.round(s[i + 1]));
                }
            }
            return sb.toString();
        }

        private float unit() { return getWidth() / 1000f; }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            cache = null;
            cacheOk = false;
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            if (cache == null) {
                try { cache = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); }
                catch (OutOfMemoryError e) { cache = null; }
            }
            if (cache == null) { drawPage(c, w, h, true); return; }
            if (!cacheOk) {
                cache.eraseColor(0);
                drawPage(new Canvas(cache), w, h, false);
                cacheOk = true;
            }
            c.drawBitmap(cache, 0, 0, null);
            if (cur.size() >= 2) {
                float u = unit();
                c.save();
                c.scale(u, u);
                float[] s = new float[cur.size()];
                for (int i = 0; i < s.length; i++) s[i] = cur.get(i);
                stroke(c, s, curStyle);
                c.restore();
            }
        }

        private void stroke(Canvas c, float[] s, int style) {
            Pens.apply(ui, pen, style);
            pen.setStrokeWidth(Pens.width(style));
            c.drawPath(Ink.pathOf(s), pen);
        }

        /** Draws the template and the writing at any size (also for the AI). */
        void drawPage(Canvas c, int w, int h, boolean withCurrent) {
            float u = w / 1000f;
            float gap = 50 * u, left = 60 * u, right = w - 50 * u;
            float y = 70 * u;
            prompt.setTextSize(25 * u);
            head.setTextSize(19 * u);
            if (pageIndex == 0 && !date.isEmpty()) {
                TextPaint d = new TextPaint(prompt);
                d.setTypeface(ui.serif);
                d.setColor(ui.fg);
                d.setTextSize(34 * u);
                c.drawText(date, left, y, d);
                y += 26 * u;
                c.drawRect(left, y, right, y + Math.max(1, 2 * u), d);
                y += 30 * u;
            }
            for (Object[] b : blocksFor(template, pageIndex)) {
                String text = (String) b[0];
                int lines = (Integer) b[1];
                boolean isHead = (Boolean) b[2];
                if (isHead) {
                    y += 22 * u;
                    c.drawText(text.toUpperCase(Locale.ROOT), left, y + 19 * u, head);
                    y += 34 * u;
                    continue;
                }
                StaticLayout l = StaticLayout.Builder.obtain(text, 0, text.length(), prompt, (int) (right - left))
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
                c.save();
                c.translate(left, y + 8 * u);
                l.draw(c);
                c.restore();
                y += l.getHeight() + 14 * u;
                for (int i = 0; i < lines; i++) {
                    y += gap;
                    if (lines > 1) {
                        prompt.setTextSize(19 * u);
                        c.drawText((i + 1) + ".", left - 2 * u, y - 10 * u, prompt);
                        prompt.setTextSize(25 * u);
                    }
                    c.drawRect(left + (lines > 1 ? 30 * u : 0), y, right, y + Math.max(1, 1.2f * u), faint);
                }
                y += 30 * u;
            }
            // The rest of the page: lines or dots.
            if (dotted(template, pageIndex)) {
                float r = Math.max(1f, 1.8f * u);
                float start = y + gap;
                for (float yy = start; yy < h - 20 * u; yy += gap * 0.8f) {
                    for (float xx = left; xx <= right; xx += gap * 0.8f) c.drawCircle(xx, yy, r, dot);
                }
            } else {
                for (float yy = y + gap; yy < h - 20 * u; yy += gap) {
                    c.drawRect(left, yy, right, yy + Math.max(1, 1.2f * u), faint);
                }
            }
            // Writing: highlighter first, so ink stays crisp on top of it.
            c.save();
            c.scale(u, u);
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < strokes.size(); i++) {
                    int st = styles.get(i);
                    if (Pens.marker(st) == (pass == 0)) stroke(c, strokes.get(i), st);
                }
            }
            if (withCurrent && cur.size() >= 2) {
                float[] s = new float[cur.size()];
                for (int i = 0; i < s.length; i++) s[i] = cur.get(i);
                stroke(c, s, curStyle);
            }
            c.restore();
        }

        /** The page as a picture 1000 pixels wide, white, for the AI. */
        Bitmap picture() {
            int w = 1000, h = Math.max(1000, Math.round(getHeight() * 1000f / Math.max(1, getWidth())));
            Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bm);
            c.drawColor(0xFFFFFFFF);
            drawPage(c, w, h, false);
            return bm;
        }

        /** Redraws just the area a stroke covers: e-ink then refreshes only that patch. */
        private void dirty(float[] s, int style) {
            float u = unit();
            float minX = s[0], maxX = s[0], minY = s[1], maxY = s[1];
            for (int i = 0; i + 1 < s.length; i += 2) {
                minX = Math.min(minX, s[i]); maxX = Math.max(maxX, s[i]);
                minY = Math.min(minY, s[i + 1]); maxY = Math.max(maxY, s[i + 1]);
            }
            dirtyPx(minX * u, minY * u, maxX * u, maxY * u, Pens.width(style) * u);
        }

        private void dirtyPx(float l, float t, float r, float b, float width) {
            // The whole view, every time: Boox shows live ink only for full-view redraws.
            // (The page and old strokes come from a cached picture, so this stays quick.)
            invalidate();
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int toolType = e.getToolType(0);
            boolean isPen = toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER;
            if (isPen) penSeen = true;
            float u = unit();
            if (u <= 0) return false;
            // Only the pen writes. Fingers turn pages (swipe sideways); a palm does nothing.
            if (!isPen && penSeen) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { downX = e.getX(); downY = e.getY(); }
                if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    float dx = e.getX() - downX, dy = e.getY() - downY;
                    if (Math.abs(dx) > ui.dp(60) && Math.abs(dx) > 2 * Math.abs(dy) && listener != null) listener.swipe(dx < 0 ? 1 : -1);
                }
                return true;
            }
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                if (isPen) requestUnbufferedDispatch(e);
            }
            boolean rub = tool == ERASER || toolType == MotionEvent.TOOL_TYPE_ERASER
                    || (e.getButtonState() & MotionEvent.BUTTON_STYLUS_PRIMARY) != 0;
            float x = e.getX() / u, y = e.getY() / u;
            if (rub) {
                for (int h = 0; h < e.getHistorySize(); h++) erase(e.getHistoricalX(h) / u, e.getHistoricalY(h) / u);
                erase(x, y);
                return true;
            }
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    curStyle = tool == MARKER ? Pens.make(0, 0, true) : Pens.pen(getContext());
                    cur.clear();
                    add(x, y);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float minX = x, maxX = x, minY = y, maxY = y;
                    if (!cur.isEmpty()) {
                        minX = Math.min(minX, cur.get(cur.size() - 2)); maxX = Math.max(maxX, cur.get(cur.size() - 2));
                        minY = Math.min(minY, cur.get(cur.size() - 1)); maxY = Math.max(maxY, cur.get(cur.size() - 1));
                    }
                    for (int h = 0; h < e.getHistorySize(); h++) {
                        float hx = e.getHistoricalX(h) / u, hy = e.getHistoricalY(h) / u;
                        add(hx, hy);
                        minX = Math.min(minX, hx); maxX = Math.max(maxX, hx);
                        minY = Math.min(minY, hy); maxY = Math.max(maxY, hy);
                    }
                    add(x, y);
                    // Redraw only around the new ink: kinder to e-ink.
                    dirtyPx(minX * u, minY * u, maxX * u, maxY * u, Pens.width(curStyle) * u);
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    add(x, y);
                    float[] s = new float[cur.size()];
                    for (int i = 0; i < s.length; i++) s[i] = cur.get(i);
                    cur.clear();
                    strokes.add(s);
                    styles.add(curStyle);
                    undo.add(new Object[]{"add", strokes.size() - 1, s, curStyle});
                    redo.clear();
                    // Draw the finished stroke into the page picture; no full-page redraw (no e-ink flash).
                    if (cache != null && cacheOk) {
                        Canvas cc = new Canvas(cache);
                        cc.scale(u, u);
                        if (Pens.marker(curStyle)) cacheOk = false; // goes under the ink: redraw that patch properly
                        else stroke(cc, s, curStyle);
                    }
                    dirty(s, curStyle);
                    if (listener != null) listener.changed();
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    if (cur.size() >= 2) {
                        float[] s = new float[cur.size()];
                        for (int i = 0; i < s.length; i++) s[i] = cur.get(i);
                        cur.clear();
                        dirty(s, curStyle);
                    } else cur.clear();
                    return true;
            }
            return true;
        }

        private void add(float x, float y) {
            int n = cur.size();
            if (n >= 2 && Math.abs(cur.get(n - 2) - x) < 0.6f && Math.abs(cur.get(n - 1) - y) < 0.6f) return;
            cur.add(x);
            cur.add(y);
        }

        private void erase(float x, float y) {
            float r = 14;
            for (int i = strokes.size() - 1; i >= 0; i--) {
                float[] s = strokes.get(i);
                for (int j = 0; j + 1 < s.length; j += 2) {
                    if (Math.abs(s[j] - x) < r && Math.abs(s[j + 1] - y) < r) {
                        int st = styles.get(i);
                        undo.add(new Object[]{"del", i, s, st});
                        redo.clear();
                        strokes.remove(i);
                        styles.remove(i);
                        cacheOk = false;
                        dirty(s, st);
                        if (listener != null) listener.changed();
                        break;
                    }
                }
            }
        }
    }
}
