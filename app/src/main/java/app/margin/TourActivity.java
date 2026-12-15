package app.margin;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * A short first-use tour: one calm page per idea, each with a small drawing of the
 * screen it talks about and, where it helps, the one button that sets it up.
 */
public class TourActivity extends Activity {
    private static final int REQ_FOLDER = 40, REQ_HOME = 41;

    private Ui ui;
    private int page;

    // {sketch, title, words, action label (or "")}
    private static final String[][] PAGES = {
            {"welcome", "Welcome to Margin", "A calm home for your tablet: read more, write more, stay focused. Here is what's where, in seven short pages.", ""},
            {"home", "Home: your day on one page", "Your intention, today's calendar, tasks, the book you're reading and how the day is going. Tap + to add something. With a pen, you write it by hand.", ""},
            {"library", "Library: your books as covers", "Choose the folder where your books live. Tap a cover to open it in your reader, and it shows on Home under Continue reading.", "Choose my book folder"},
            {"notes", "Notes: write with the pen", "Notebook opens Boox Notes. Journal is a page with a gentle template that you fill in with the pen. Only the pen writes: fingers turn pages.", ""},
            {"focus", "Focus: one thing at a time", "Choose reading or writing and how long. Margin opens it and keeps other apps one step further away until the time is up.", ""},
            {"ai", "AI, only if you want it", "Add your own key and Margin writes a short summary of your day, reads your handwriting and helps plan. Gemini is free to start. Everything works without it.", "Set up AI"},
            {"gestures", "Fingers move, the pen writes", "Double-tap empty space to lock the tablet. Swipe down for notifications, up for Apps. Tap with two fingers to clean the screen. Press the pen's button twice to open your journal.", "Choose my gestures"},
            {"gear", "Make Margin your home", "Settings sits at the foot of the side bar: themes, apps, gestures, AI and more. Last step: choose Margin as your home screen.", "Make Margin my home screen"},
    };

    static boolean due(Context c) { return !Store.prefs(c).getBoolean("toured", false); }

    static void open(Activity a) { open(a, 0); }

    static void open(Activity a, int page) {
        a.startActivity(new Intent(a, TourActivity.class).putExtra("page", page));
        a.overridePendingTransition(0, 0);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Store.prefs(this).edit().putBoolean("toured", true).apply();
        page = Math.max(0, Math.min(PAGES.length - 1, b != null ? b.getInt("page") : getIntent().getIntExtra("page", 0)));
        show();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("page", page);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Ui.tuckNavigation(this);
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(0, 0);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void show() {
        ui = new Ui(this);
        ui.apply(this);
        String[] pg = PAGES[page];
        LinearLayout col = ui.col();
        col.setFitsSystemWindows(true);

        LinearLayout top = ui.row();
        top.setPadding(0, ui.dp(18), 0, 0);
        top.addView(ui.label((page + 1) + " of " + PAGES.length), Ui.weight(1));
        top.addView(ui.link(page == PAGES.length - 1 ? "Close" : "Skip", v -> finish()), Ui.wrap());
        col.addView(top, Ui.fill());

        // The drawing grows with the screen (a third of its height, within reason).
        int screen = (int) (getResources().getDisplayMetrics().heightPixels / getResources().getDisplayMetrics().density);
        ui.flex(col, 120);
        Sketch sk = new Sketch(this, ui, pg[0]);
        col.addView(sk, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(Math.max(240, Math.min(440, screen * 0.36f)))));
        ui.flex(col, 72);
        TextView title = ui.title(pg[1]);
        title.setTextSize(30 * ui.scale);
        ui.add(col, title, 16);
        TextView words = ui.body(pg[2]);
        words.setTextColor(ui.muted);
        ui.add(col, words, 12);
        if (!pg[3].isEmpty()) ui.add(col, ui.button(pg[3], v -> act(pg[0])), 22);
        if ("welcome".equals(pg[0])) {
            android.widget.EditText name = ui.field("Your name (optional)", false);
            name.setSingleLine(true);
            name.setText(Store.prefs(this).getString("userName", ""));
            name.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence t, int a, int b, int c) {}
                @Override public void onTextChanged(CharSequence t, int a, int b, int c) {}
                @Override public void afterTextChanged(android.text.Editable e) {
                    Store.prefs(TourActivity.this).edit().putString("userName", e.toString().trim()).apply();
                }
            });
            ui.add(col, name, 22);
        }
        ui.flex(col, 600);

        // Dots and the way on.
        LinearLayout foot = ui.row();
        foot.setPadding(0, ui.dp(12), 0, ui.dp(20));
        if (page > 0) foot.addView(ui.link("‹ Back", v -> go(page - 1)), Ui.wrap());
        LinearLayout dots = ui.row();
        dots.setGravity(Gravity.CENTER);
        for (int i = 0; i < PAGES.length; i++) {
            View d = new View(this);
            boolean on = i == page;
            d.setBackground(ui.box(ui.fg, 1f, on ? (ui.clay ? ui.accent : ui.fg) : ui.bg, 5));
            dots.addView(d, ui.margins(new LinearLayout.LayoutParams(ui.dp(on ? 18 : 9), ui.dp(9)), 4, 0, 4, 0));
        }
        foot.addView(dots, Ui.weight(1));
        boolean last = page == PAGES.length - 1;
        foot.addView(ui.solid(last ? "Start" : "Next  ›", v -> { if (last) finish(); else go(page + 1); }),
                new LinearLayout.LayoutParams(ui.dp(150), ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(foot, Ui.fill());

        // A finger swipe turns the page too.
        final float[] down = new float[2];
        col.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { down[0] = e.getX(); down[1] = e.getY(); return true; }
            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                float dx = e.getX() - down[0], dy = e.getY() - down[1];
                if (Math.abs(dx) > ui.dp(70) && Math.abs(dx) > 2 * Math.abs(dy)) {
                    if (dx < 0 && page < PAGES.length - 1) go(page + 1);
                    else if (dx > 0 && page > 0) go(page - 1);
                }
                return true;
            }
            return true;
        });
        setContentView(ui.page(col, 620));
    }

    private void go(int p) {
        page = Math.max(0, Math.min(PAGES.length - 1, p));
        show();
    }

    private void act(String what) {
        switch (what) {
            case "library":
                try { startActivityForResult(Library.pickFolderIntent(), REQ_FOLDER); }
                catch (Exception e) { Toast.makeText(this, "No folder picker on this device", Toast.LENGTH_LONG).show(); }
                break;
            case "ai":
                SettingsActivity.open(this, "ai");
                break;
            case "gestures":
                SettingsActivity.open(this, "gestures");
                break;
            default:
                RoleManager rm = getSystemService(RoleManager.class);
                try {
                    if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                        startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_HOME);
                        return;
                    }
                } catch (Exception ignored) {}
                try { startActivity(new Intent(android.provider.Settings.ACTION_HOME_SETTINGS)); }
                catch (Exception e) { Toast.makeText(this, "Choose Margin under Settings → Apps → Default apps → Home", Toast.LENGTH_LONG).show(); }
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_FOLDER && res == RESULT_OK && data != null && data.getData() != null) {
            Library.keepFolder(this, data.getData());
            Store.prefs(this).edit().putLong("libraryScanned", 0).apply();
            Toast.makeText(this, "Folder added", Toast.LENGTH_SHORT).show();
            go(page + 1);
        } else if (req == REQ_HOME && res == RESULT_OK) {
            finish();
        }
    }

    /** Small line drawings of Margin's screens, in the current theme. */
    static final class Sketch extends View {
        private final Ui ui;
        private final String kind;
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
                text = new Paint(Paint.ANTI_ALIAS_FLAG), accent = new Paint(Paint.ANTI_ALIAS_FLAG);

        Sketch(Context c, Ui ui, String kind) {
            super(c);
            this.ui = ui;
            this.kind = kind;
            line.setStyle(Paint.Style.STROKE);
            line.setColor(ui.fg);
            line.setStrokeWidth(ui.dp(1.5f * ui.stroke));
            line.setStrokeCap(Paint.Cap.ROUND);
            fill.setColor(ui.mono ? ui.fg : ui.muted);
            text.setColor(ui.muted);
            text.setTypeface(ui.sansBold);
            text.setLetterSpacing(0.12f);
            accent.setColor(ui.accent);
            accent.setStrokeWidth(ui.dp(2.5f));
            accent.setStrokeCap(Paint.Cap.ROUND);
        }

        private float d(float v) { return ui.dp(v); }

        @Override
        protected void onDraw(Canvas c) {
            float h = getHeight(), w = Math.min(getWidth(), h * 0.78f);
            float left = (getWidth() - w) / 2f;
            RectF page = new RectF(left, d(4), left + w, h - d(4));
            Paint paper = new Paint(Paint.ANTI_ALIAS_FLAG);
            paper.setColor(ui.card);
            c.drawRoundRect(page, d(14 * ui.round), d(14 * ui.round), paper);
            c.drawRoundRect(page, d(14 * ui.round), d(14 * ui.round), line);
            float x0 = page.left + d(18), x1 = page.right - d(18);
            float y = page.top + d(22);
            text.setTextSize(d(9));
            switch (kind) {
                case "welcome": {
                    // The logo: a page with a red margin and an italic m.
                    float cx = page.centerX(), cy = page.centerY();
                    RectF logo = new RectF(cx - d(54), cy - d(66), cx + d(54), cy + d(66));
                    Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
                    bg.setColor(ui.bg);
                    c.drawRoundRect(logo, d(10), d(10), bg);
                    c.drawRoundRect(logo, d(10), d(10), line);
                    c.drawLine(logo.left + d(26), logo.top + d(10), logo.left + d(26), logo.bottom - d(10), accent);
                    Paint m = new Paint(Paint.ANTI_ALIAS_FLAG);
                    m.setColor(ui.fg);
                    m.setTypeface(ui.serifItalic);
                    m.setTextSize(d(64));
                    m.setTextAlign(Paint.Align.CENTER);
                    c.drawText("m", cx + d(10), cy + d(18), m);
                    break;
                }
                case "home": {
                    c.drawText("TUESDAY", x0, y, text);
                    y += d(26);
                    Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
                    big.setColor(ui.fg);
                    big.setTypeface(ui.serif);
                    big.setTextSize(d(22));
                    c.drawText("15 December", x0, y, big);
                    y += d(8);
                    c.drawLine(x0, y, x1, y, line);
                    y += d(12);
                    bars(c, x0, x1, y, 2);
                    y += d(26);
                    String[] secs = {"INTENTION", "SCHEDULE", "TASKS", "CONTINUE READING"};
                    for (String s : secs) {
                        c.drawText(s, x0, y, text);
                        y += d(10);
                        if (s.equals("TASKS")) {
                            for (int i = 0; i < 2; i++) {
                                c.drawRect(x0, y, x0 + d(9), y + d(9), line);
                                c.drawRect(x0 + d(16), y + d(3), x0 + d(16) + (x1 - x0) * (i == 0 ? 0.5f : 0.35f), y + d(6), fill);
                                y += d(15);
                            }
                        } else {
                            bars(c, x0, x1, y, 1);
                            y += d(10);
                        }
                        y += d(12);
                    }
                    tabBar(c, page, 0);
                    break;
                }
                case "library": {
                    c.drawText("LIBRARY", x0, y, text);
                    y += d(14);
                    float gap = d(10), cw = (x1 - x0 - 2 * gap) / 3f, ch = cw * 1.4f;
                    Paint cov = new Paint(Paint.ANTI_ALIAS_FLAG);
                    cov.setColor(ui.cover);
                    for (int r = 0; r < 2; r++) for (int k = 0; k < 3; k++) {
                        float cx = x0 + k * (cw + gap), cy = y + r * (ch + gap);
                        RectF b = new RectF(cx, cy, cx + cw, cy + ch);
                        c.drawRect(b, cov);
                        c.drawRect(b, line);
                        c.drawLine(cx + d(7), cy + d(6), cx + d(7), cy + ch - d(6), accent);
                        c.drawRect(cx + d(12), cy + d(10), cx + cw - d(8), cy + d(13), fill);
                    }
                    tabBar(c, page, 1);
                    break;
                }
                case "notes": {
                    c.drawText("TUESDAY 15 DECEMBER", x0, y, text);
                    y += d(10);
                    c.drawLine(x0, y, x1, y, line);
                    y += d(22);
                    text.setColor(ui.accent);
                    c.drawText("MORNING", x0, y, text);
                    text.setColor(ui.muted);
                    y += d(18);
                    Paint faint = new Paint();
                    faint.setColor(ui.faint);
                    faint.setStrokeWidth(d(1));
                    Paint pen = Ink.pen(ui, ui.fg, 1.6f);
                    for (int i = 0; i < 7; i++) {
                        y += d(22);
                        c.drawLine(x0, y, x1, y, faint);
                        if (i < 3) scribble(c, x0 + d(4), y - d(4), (x1 - x0) * (0.65f - i * 0.12f), pen);
                    }
                    break;
                }
                case "focus": {
                    float cx = page.centerX(), cy = page.centerY() - d(10), r = Math.min(w, h) * 0.28f;
                    Paint ring = new Paint(line);
                    ring.setStrokeWidth(d(5));
                    ring.setColor(ui.soft);
                    c.drawCircle(cx, cy, r, ring);
                    Paint arc = new Paint(ring);
                    arc.setColor(ui.accent);
                    c.drawArc(new RectF(cx - r, cy - r, cx + r, cy + r), -90, 250, false, arc);
                    Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
                    big.setColor(ui.fg);
                    big.setTypeface(ui.serif);
                    big.setTextSize(d(30));
                    big.setTextAlign(Paint.Align.CENTER);
                    c.drawText("25", cx, cy + d(6), big);
                    text.setTextAlign(Paint.Align.CENTER);
                    c.drawText("MINUTES OF READING", cx, cy + r + d(30), text);
                    text.setTextAlign(Paint.Align.LEFT);
                    break;
                }
                case "ai": {
                    c.drawText("15 DECEMBER", x0, y, text);
                    y += d(22);
                    for (int i = 0; i < 4; i++) {
                        c.drawRect(x0, y, x0 + (x1 - x0) * (i == 3 ? 0.55f : 1f), y + d(5), fill);
                        y += d(14);
                    }
                    // A sparkle: the AI's mark.
                    float sx = page.centerX(), sy = page.centerY() + d(40), s = d(26);
                    android.graphics.Path p = new android.graphics.Path();
                    p.moveTo(sx, sy - s);
                    p.quadTo(sx, sy, sx + s, sy);
                    p.quadTo(sx, sy, sx, sy + s);
                    p.quadTo(sx, sy, sx - s, sy);
                    p.quadTo(sx, sy, sx, sy - s);
                    Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
                    sp.setColor(ui.accent);
                    c.drawPath(p, sp);
                    break;
                }
                case "gestures": {
                    // A double tap, a swipe each way, and the pen's button.
                    float cx = page.centerX(), cy = page.top + (page.height()) * 0.38f;
                    Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
                    ring.setStyle(Paint.Style.STROKE);
                    ring.setStrokeWidth(d(2));
                    ring.setColor(ui.accent);
                    c.drawCircle(cx, cy, d(10), fill);
                    c.drawCircle(cx, cy, d(20), ring);
                    c.drawCircle(cx, cy, d(30), ring);
                    Paint arrow = new Paint(line);
                    arrow.setStrokeWidth(d(2));
                    arrow.setStrokeCap(Paint.Cap.ROUND);
                    float ax = x0 + d(14), bx = x1 - d(14), top = cy - d(34), bottom = cy + d(34);
                    c.drawLine(ax, top, ax, bottom, arrow);
                    c.drawLine(ax - d(7), bottom - d(8), ax, bottom, arrow);
                    c.drawLine(ax + d(7), bottom - d(8), ax, bottom, arrow);
                    c.drawLine(bx, top, bx, bottom, arrow);
                    c.drawLine(bx - d(7), top + d(8), bx, top, arrow);
                    c.drawLine(bx + d(7), top + d(8), bx, top, arrow);
                    // The pen, with its button.
                    float py = page.bottom - d(48);
                    Paint pen = new Paint(line);
                    pen.setStrokeWidth(d(9));
                    pen.setStrokeCap(Paint.Cap.ROUND);
                    c.drawLine(cx - d(44), py + d(14), cx + d(36), py - d(10), pen);
                    c.drawCircle(cx + d(4), py, d(4), accent);
                    break;
                }
                default: {
                    // Settings at the foot of the side bar.
                    c.drawText("TUESDAY · GOOD MORNING", x0, y, text);
                    float gx = x1 - d(6), gy = y - d(4);
                    Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
                    ring.setStyle(Paint.Style.STROKE);
                    ring.setStrokeWidth(d(2));
                    ring.setColor(ui.accent);
                    c.drawCircle(gx, gy, d(16), ring);
                    c.drawCircle(gx, gy, d(4), line);
                    for (int i = 0; i < 8; i++) {
                        double a = Math.PI * i / 4;
                        c.drawLine(gx + (float) Math.cos(a) * d(6), gy + (float) Math.sin(a) * d(6),
                                gx + (float) Math.cos(a) * d(9), gy + (float) Math.sin(a) * d(9), line);
                    }
                    y += d(26);
                    Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
                    big.setColor(ui.fg);
                    big.setTypeface(ui.serif);
                    big.setTextSize(d(22));
                    c.drawText("15 December", x0, y, big);
                    y += d(8);
                    c.drawLine(x0, y, x1, y, line);
                    y += d(16);
                    bars(c, x0, x1, y, 3);
                    tabBar(c, page, 0);
                }
            }
        }

        private void bars(Canvas c, float x0, float x1, float y, int n) {
            for (int i = 0; i < n; i++) {
                c.drawRect(x0, y + i * d(9), x0 + (x1 - x0) * (i == n - 1 ? 0.6f : 1f), y + i * d(9) + d(4), fill);
            }
        }

        private void scribble(Canvas c, float x, float y, float len, Paint pen) {
            android.graphics.Path p = new android.graphics.Path();
            p.moveTo(x, y);
            float step = d(7);
            for (float t = 0; t < len; t += step) {
                p.quadTo(x + t + step / 2, y - d(8) * (((int) (t / step)) % 2 == 0 ? 1 : 0.4f), x + t + step, y);
            }
            c.drawPath(p, pen);
        }

        private void tabBar(Canvas c, RectF page, int on) {
            float y = page.bottom - d(26);
            c.drawLine(page.left, y - d(12), page.right, y - d(12), line);
            float step = (page.width() - d(40)) / 5f;
            for (int i = 0; i < 6; i++) {
                float x = page.left + d(20) + i * step;
                Paint p = i == on ? accent : fill;
                c.drawCircle(x, y + d(2), d(i == on ? 4 : 3), p);
            }
        }
    }
}
