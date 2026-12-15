package app.margin;

import android.content.Context;
import android.graphics.Paint;

/**
 * The pen box: colours, sizes and the highlighter. A stroke's style is one small
 * number saved in front of its points ("@17 x,y x,y"); style 0 (ink, medium) is
 * written as nothing, so older pages read exactly as before.
 */
final class Pens {
    private Pens() {}

    static final String[] COLOR_NAMES = {"Ink", "Blue", "Red", "Green", "Purple"};
    private static final int[] COLORS = {0, 0xFF1F5FBF, 0xFFCC3326, 0xFF2E7D3A, 0xFF7A3DB0};
    /** Sizes in order of the menu: fine, medium, bold. Index 0 is medium (the default). */
    static final String[] SIZE_NAMES = {"Medium", "Fine", "Bold"};
    static final int[] SIZE_ORDER = {1, 0, 2};
    private static final float[] SIZES = {3f, 1.9f, 5.2f};
    static final int MARKER = 0x100;
    private static final int MARKER_COLOR = 0x66FFD21F;

    static int color(int style) { return style & 0xF; }
    static int size(int style) { return (style >> 4) & 0xF; }
    static boolean marker(int style) { return (style & MARKER) != 0; }
    static int make(int color, int size, boolean marker) { return (color & 0xF) | ((size & 0xF) << 4) | (marker ? MARKER : 0); }

    static int colorValue(Ui ui, int i) { return i <= 0 || i >= COLORS.length ? ui.fg : COLORS[i]; }

    /** Width in page units (a page is 1000 wide). */
    static float width(int style) {
        if (marker(style)) return 18f;
        int s = size(style);
        return SIZES[s < SIZES.length ? s : 0];
    }

    static void apply(Ui ui, Paint p, int style) {
        p.setColor(marker(style) ? MARKER_COLOR : colorValue(ui, color(style)));
        p.setStrokeCap(marker(style) ? Paint.Cap.SQUARE : Paint.Cap.ROUND);
    }

    /** The pen you write with now (colour and size), kept between pages and days. */
    static int pen(Context c) { return Store.prefs(c).getInt("penStyle", 0) & 0xFF; }
    static void setPen(Context c, int style) { Store.prefs(c).edit().putInt("penStyle", style & 0xFF).apply(); }

    /** A round swatch; the chosen one has a ring around it. */
    static android.view.View swatch(Context c, Ui ui, int color, int dotDp, boolean on, String name,
                                    android.view.View.OnClickListener l) {
        android.widget.FrameLayout f = new android.widget.FrameLayout(c);
        android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
        ring.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        ring.setColor(0);
        if (on) ring.setStroke(Math.max(2, ui.dp(2)), ui.fg);
        f.setBackground(ring);
        android.view.View dot = new android.view.View(c);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(color);
        dot.setBackground(g);
        f.addView(dot, new android.widget.FrameLayout.LayoutParams(ui.dp(dotDp), ui.dp(dotDp), android.view.Gravity.CENTER));
        f.setContentDescription(name);
        f.setClickable(true);
        f.setOnClickListener(l);
        return f;
    }
}
