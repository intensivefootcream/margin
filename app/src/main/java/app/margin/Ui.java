package app.margin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Everything visual lives here: the paper palette, the type scale and small
 * factory methods for e-ink friendly views. E-ink rules followed everywhere:
 * pure black on white (or the inverse), no animations, no ripples, no shadows,
 * thin rules instead of cards, big touch targets.
 */
final class Ui {
    final Context c;
    final float density;
    final float scale;
    final boolean ink;
    /** "paper" (default), "clay" (warm cream and coral) or "mono" (black and white, sharpest on e-ink). */
    final String theme;
    final boolean clay, mono;
    /** bg/fg: page and ink. muted: quiet text. soft: pressed and selected fills. line: frames and rules
     *  between rows. card: filled cards (Clay). cover/faint: paper covers and writing lines. */
    final int bg, fg, muted, soft, accent, line, card, onAccent, cover, coverLine, faint;
    /** Frames are drawn this much thicker (Monochrome), corners this much rounder. */
    final float stroke, round;
    final Typeface serif, serifBold, serifItalic, sans, sansBold;

    Ui(Context c) { this(c, null); }

    /** With a theme name, draws in that theme whatever is chosen (for previews). */
    Ui(Context c, String forceTheme) {
        this.c = c;
        SharedPreferences p = Store.prefs(c);
        density = c.getResources().getDisplayMetrics().density;
        scale = p.getFloat("textScale", 1f);
        ink = p.getBoolean("ink", false);
        String t = forceTheme != null ? forceTheme : p.getString("theme", "paper");
        theme = "clay".equals(t) || "mono".equals(t) ? t : "paper";
        clay = "clay".equals(theme);
        mono = "mono".equals(theme);
        if (clay) {
            // The Claude design guide, tuned for e-ink: white paper, no tinted card fills
            // (they turn to grey speckle on colour e-ink), darker hairlines and greys so
            // they survive the screen, and the guide's deeper coral (primary-active).
            bg = ink ? 0xFF181715 : 0xFFFFFFFF;
            fg = ink ? 0xFFFAF9F5 : 0xFF141413;
            muted = ink ? 0xFFB8B4AC : 0xFF4D4B46;
            soft = ink ? 0xFF252320 : 0xFFE8E0D2;
            line = ink ? 0xFF4A4640 : 0xFFC4B9A8;
            card = ink ? 0xFF181715 : 0xFFFFFFFF;
            accent = ink ? 0xFFE0957A : 0xFFA9583E;
            onAccent = 0xFFFFFFFF;
            cover = ink ? 0xFF252320 : 0xFFF5F0E8;
            coverLine = ink ? 0xFF6C6A64 : 0xFFB3A794;
            faint = ink ? 0xFF4A4640 : 0xFFC9BFB0;
            stroke = 1f;
            round = 1.2f;
        } else if (mono) {
            // Pure black and white, no greys for text: the crispest on black-and-white e-ink.
            bg = ink ? Color.BLACK : Color.WHITE;
            fg = ink ? Color.WHITE : Color.BLACK;
            muted = ink ? 0xFFDDDDDD : 0xFF222222;
            soft = ink ? 0xFF333333 : 0xFFCCCCCC;
            line = fg;
            card = bg;
            accent = fg;
            onAccent = bg;
            cover = bg;
            coverLine = fg;
            faint = ink ? 0xFF777777 : 0xFF888888;
            stroke = 1.6f;
            round = 0.6f;
        } else {
            bg = ink ? Color.BLACK : Color.WHITE;
            fg = ink ? Color.WHITE : Color.BLACK;
            muted = ink ? 0xFFB0B0B0 : 0xFF4A4A4A;
            soft = ink ? 0xFF2A2A2A : 0xFFE4E4E4;
            line = muted;
            card = bg;
            String a = p.getString("accent", "red");
            switch (a) {
                case "blue": accent = ink ? 0xFF8FB4FF : 0xFF1D4E9E; break;
                case "green": accent = ink ? 0xFF8FD19E : 0xFF2C6B3A; break;
                case "none": accent = fg; break;
                default: accent = ink ? 0xFFFF8A80 : 0xFFB3261E;
            }
            onAccent = 0xFFFFFFFF;
            cover = ink ? 0xFF161616 : 0xFFF6F3EC;
            coverLine = ink ? 0xFF5A5A5A : 0xFFB8B2A6;
            faint = ink ? 0xFF3A3A3A : 0xFFCFC9BD;
            stroke = 1f;
            round = 1f;
        }
        Typeface[] clayFonts = clay ? clayFonts(c) : null;
        if (clayFonts != null) {
            // The guide's type: a book serif for headings (Source Serif 4, the closest free face
            // to Copernicus / Tiempos) and Inter for everything else. Both SIL Open Font Licence.
            serif = clayFonts[0];
            serifItalic = clayFonts[1];
            serifBold = Typeface.create(serif, Typeface.BOLD);
            sans = clayFonts[2];
            sansBold = clayFonts[3];
        } else {
            serif = Typeface.create("serif", Typeface.NORMAL);
            serifBold = Typeface.create("serif", Typeface.BOLD);
            serifItalic = Typeface.create("serif", Typeface.ITALIC);
            // Monochrome uses the medium weight for small text: thin strokes break up on e-ink.
            sans = Typeface.create(mono ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL);
            sansBold = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        }
    }

    private static Typeface[] clayCache;

    /** Clay's four faces from the app's assets, loaded once; null if they can't be read. */
    private static synchronized Typeface[] clayFonts(Context c) {
        if (clayCache != null) return clayCache;
        try {
            android.content.res.AssetManager a = c.getApplicationContext().getAssets();
            clayCache = new Typeface[]{
                    Typeface.createFromAsset(a, "fonts/clay_serif.ttf"),
                    Typeface.createFromAsset(a, "fonts/clay_serif_italic.ttf"),
                    Typeface.createFromAsset(a, "fonts/clay_sans.ttf"),
                    Typeface.createFromAsset(a, "fonts/clay_sans_medium.ttf")};
        } catch (RuntimeException e) {
            clayCache = null;
        }
        return clayCache;
    }

    int dp(float v) { return Math.round(v * density); }

    /** Paints the window: paper or ink, status bar to match. */
    void apply(Activity a) {
        Window w = a.getWindow();
        View decor = w.getDecorView(); // creates the decor; getInsetsController() crashes without it
        w.setBackgroundDrawable(new ColorDrawable(bg));
        w.setStatusBarColor(bg);
        w.setNavigationBarColor(bg);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController ic = w.getInsetsController();
            if (ic != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                ic.setSystemBarsAppearance(ink ? 0 : mask, mask);
            }
        } else {
            View d = decor;
            int flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            d.setSystemUiVisibility(ink ? 0 : flags);
        }
    }

    /** Android's bar (taskbar or buttons) is tucked away by default: Margin's tabs do its job. */
    static boolean hideNavDefault(Context c) {
        return true;
    }

    /** Android's top bar (time, battery, Wi-Fi) is hidden by default: Home shows them itself. */
    static boolean hideTopBar(Context c) {
        return Store.prefs(c).getBoolean("hideTopBar", true);
    }

    /** "Wi-Fi", "Mobile data", "Ethernet" or "Offline", for the corner of Home. */
    static String network(Context c) {
        try {
            android.net.ConnectivityManager cm = c.getSystemService(android.net.ConnectivityManager.class);
            android.net.NetworkCapabilities nc = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (nc == null || !nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)) return "Offline";
            if (nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) return "Wi-Fi";
            if (nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)) return "Mobile data";
            if (nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)) return "Ethernet";
            return "Online";
        } catch (Exception e) {
            return "";
        }
    }

    /** True when Android shows Back/Home/Recents buttons (not gesture navigation). */
    static boolean buttonNavigation(Context c) {
        try {
            int id = android.content.res.Resources.getSystem().getIdentifier("config_navBarInteractionMode", "integer", "android");
            if (id != 0) return android.content.res.Resources.getSystem().getInteger(id) != 2;
        } catch (Exception ignored) {}
        return true;
    }

    /**
     * On Margin's own pages the tab bar is the bottom bar: with button navigation,
     * Android's button bar is tucked away (swipe up from the bottom edge to show it).
     */
    static void tuckNavigation(Activity a) {
        android.content.SharedPreferences sp = Store.prefs(a);
        if (!sp.getBoolean("navReset183", false)) {
            // 1.8.3: the bar is hidden for everyone once, whatever an older version chose.
            sp.edit().remove("hideNavBar").putBoolean("navReset183", true).apply();
        }
        boolean hide = sp.getBoolean("hideNavBar", hideNavDefault(a));
        boolean top = hideTopBar(a);
        Window w = a.getWindow();
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController ic = w.getDecorView() != null ? w.getInsetsController() : null;
            if (ic == null) return;
            if (hide || top) ic.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            if (hide) ic.hide(android.view.WindowInsets.Type.navigationBars());
            else ic.show(android.view.WindowInsets.Type.navigationBars());
            if (top) ic.hide(android.view.WindowInsets.Type.statusBars());
            else ic.show(android.view.WindowInsets.Type.statusBars());
        } else {
            View d = w.getDecorView();
            int f = d.getSystemUiVisibility();
            int nav = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION, full = View.SYSTEM_UI_FLAG_FULLSCREEN;
            f = hide ? f | nav : f & ~nav;
            f = top ? f | full : f & ~full;
            f = hide || top ? f | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY : f & ~View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
            d.setSystemUiVisibility(f);
        }
    }

    /** The window's colour for dialogs and the clean-screen flash. */
    int dialogTheme() {
        return ink ? AlertDialog.THEME_DEVICE_DEFAULT_DARK : AlertDialog.THEME_DEVICE_DEFAULT_LIGHT;
    }

    AlertDialog.Builder dialog() { return new AlertDialog.Builder(c, dialogTheme()); }

    // ---- text ---------------------------------------------------------------

    TextView text(CharSequence s, float sp, Typeface tf, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp * scale);
        t.setTypeface(tf);
        t.setTextColor(color);
        t.setIncludeFontPadding(true);
        return t;
    }

    /** Big serif page title. */
    TextView title(CharSequence s) {
        TextView t = text(s, 34, serif, fg);
        t.setLetterSpacing(-0.01f);
        return t;
    }

    /** Serif heading inside a page. */
    TextView heading(CharSequence s) { return text(s, 22, serif, fg); }

    /** Small spaced capitals that name a section. */
    TextView label(CharSequence s) {
        TextView t = text(s.toString().toUpperCase(), 12, sansBold, muted);
        t.setLetterSpacing(0.14f);
        return t;
    }

    TextView body(CharSequence s) {
        TextView t = text(s, 18, serif, fg);
        t.setLineSpacing(0, 1.25f);
        return t;
    }

    TextView meta(CharSequence s) { return text(s, 13.5f, sans, muted); }

    /** Underlined text that acts like a link. */
    /** A small, quiet button: a word in a thin rounded frame (no underlined links). */
    TextView link(CharSequence s, View.OnClickListener l) {
        TextView t = text(s, 14, sans, fg);
        t.setGravity(android.view.Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(dp(16), dp(7), dp(16), dp(7));
        t.setMinHeight(dp(36));
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        StateListDrawable st = new StateListDrawable();
        st.addState(new int[]{android.R.attr.state_pressed}, box(fg, 1f, soft, 18));
        st.addState(new int[]{}, box(line, 1f, bg, 18));
        t.setBackground(st);
        t.setClickable(true);
        t.setFocusable(true);
        t.setOnClickListener(l);
        return t;
    }

    /** A round button holding one line icon, for actions that are better shown than named. */
    View iconButton(int res, String description, View.OnClickListener l) {
        FrameLayout f = new FrameLayout(c);
        android.widget.ImageView i = icon(res, 22, fg);
        f.addView(i, new FrameLayout.LayoutParams(dp(22), dp(22), android.view.Gravity.CENTER));
        StateListDrawable st = new StateListDrawable();
        st.addState(new int[]{android.R.attr.state_pressed}, box(fg, 1f, soft, 22));
        st.addState(new int[]{}, box(line, 1f, bg, 22));
        f.setBackground(st);
        f.setContentDescription(description);
        f.setClickable(true);
        f.setFocusable(true);
        f.setOnClickListener(l);
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        f.setMinimumWidth(dp(44));
        f.setMinimumHeight(dp(44));
        return f;
    }

    // ---- icons --------------------------------------------------------------

    /** One of Margin's line icons, tinted to the palette. */
    android.widget.ImageView icon(int res, float sizeDp, int color) {
        android.widget.ImageView v = new android.widget.ImageView(c);
        v.setImageResource(res);
        v.setImageTintList(android.content.res.ColorStateList.valueOf(color));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return v;
    }

    /** An app icon in calm greys (unless colour icons are switched on). */
    android.widget.ImageView appIcon(Drawable d, float sizeDp) {
        android.widget.ImageView v = new android.widget.ImageView(c);
        if (d != null) {
            Drawable m = d.mutate();
            if (!Store.prefs(c).getBoolean("colorIcons", false)) {
                android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
                cm.setSaturation(0);
                m.setColorFilter(new android.graphics.ColorMatrixColorFilter(cm));
            }
            v.setImageDrawable(m);
        }
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return v;
    }

    // ---- shapes -------------------------------------------------------------

    GradientDrawable box(int stroke, float strokeDp, int fill, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        if (strokeDp > 0) g.setStroke(Math.max(1, dp(strokeDp * this.stroke)), stroke);
        g.setCornerRadius(dp(radiusDp * round));
        return g;
    }

    /** Pressed feedback without ripples: a flat grey that e-ink can draw in one pass. */
    void press(View v) { press(v, null); }

    void press(View v, Drawable normal) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(soft));
        s.addState(new int[]{}, normal != null ? normal : new ColorDrawable(Color.TRANSPARENT));
        v.setBackground(s);
        v.setClickable(true);
        v.setFocusable(true);
    }

    View rule() { return rule(1); }

    View rule(float thickDp) {
        View v = new View(c);
        v.setBackgroundColor(fg);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Math.max(1, dp(thickDp))));
        return v;
    }

    View space(float hDp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(hDp)));
        return v;
    }

    // ---- controls -----------------------------------------------------------

    /** Outlined button: black frame on paper, grey when pressed. */
    TextView button(CharSequence s, View.OnClickListener l) {
        TextView t = text(s, 16, sansBold, fg);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(52 * Math.min(scale, 1.2f)));
        t.setPadding(dp(18), dp(10), dp(18), dp(10));
        StateListDrawable st = new StateListDrawable();
        st.addState(new int[]{android.R.attr.state_pressed}, box(clay ? line : fg, clay ? 1f : 1.5f, soft, 6));
        st.addState(new int[]{}, box(clay ? line : fg, clay ? 1f : 1.5f, clay ? card : bg, 6));
        t.setBackground(st);
        t.setClickable(true);
        t.setFocusable(true);
        t.setOnClickListener(l);
        return t;
    }

    /** The main action on a screen: a heavier frame, not a black slab (calmer on e-ink). */
    TextView solid(CharSequence s, View.OnClickListener l) {
        if (clay) {
            // Clay's main action: a coral button with white words.
            TextView t = text(s, 16.5f, sansBold, onAccent);
            t.setGravity(Gravity.CENTER);
            t.setMinHeight(dp(54 * Math.min(scale, 1.2f)));
            t.setPadding(dp(18), dp(10), dp(18), dp(10));
            StateListDrawable st = new StateListDrawable();
            st.addState(new int[]{android.R.attr.state_pressed}, box(accent, 0, ink ? 0xFFB86A50 : 0xFFA9583E, 8));
            st.addState(new int[]{}, box(accent, 0, accent, 8));
            t.setBackground(st);
            t.setClickable(true);
            t.setFocusable(true);
            t.setOnClickListener(l);
            return t;
        }
        TextView t = text(s, 16.5f, sansBold, fg);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(54 * Math.min(scale, 1.2f)));
        t.setPadding(dp(18), dp(10), dp(18), dp(10));
        StateListDrawable st = new StateListDrawable();
        st.addState(new int[]{android.R.attr.state_pressed}, box(fg, 2.5f, soft, 8));
        st.addState(new int[]{}, box(fg, 2.5f, bg, 8));
        t.setBackground(st);
        t.setClickable(true);
        t.setFocusable(true);
        t.setOnClickListener(l);
        return t;
    }

    /** A small selectable chip; the selected one has a heavy frame. */
    TextView chip(CharSequence s, boolean selected, View.OnClickListener l) {
        TextView t = text(s, 14.5f, selected ? sansBold : sans, selected ? fg : muted);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(42));
        t.setMinWidth(dp(54));
        t.setPadding(dp(14), dp(6), dp(14), dp(6));
        t.setBackground(selected ? box(clay ? accent : fg, 2.5f, bg, 21) : box(line, 1f, bg, 21)); // a frame, not a grey fill (e-ink)
        t.setClickable(true);
        t.setOnClickListener(l);
        return t;
    }

    EditText field(CharSequence hint, boolean multiLine) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setTextColor(fg);
        e.setHintTextColor(muted);
        e.setTypeface(serif);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18 * scale);
        e.setBackground(box(line, 1f, bg, 8));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        if (multiLine) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setGravity(Gravity.TOP | Gravity.START);
            e.setMinLines(3);
        } else {
            e.setSingleLine(true);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        }
        return e;
    }

    // ---- layout -------------------------------------------------------------

    LinearLayout col() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout row() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    static LinearLayout.LayoutParams fill() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    static LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w);
    }

    LinearLayout.LayoutParams margins(LinearLayout.LayoutParams lp, float l, float t, float r, float b) {
        lp.setMargins(dp(l), dp(t), dp(r), dp(b));
        return lp;
    }

    /**
     * Breathing room between sections: nothing extra when the page is full, and up to
     * maxDp when there's space left, shared evenly, so a page never looks crammed.
     */
    void flex(LinearLayout col, float maxDp) {
        Gap g = new Gap(c, dp(maxDp));
        col.addView(g, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    static final class Gap extends View {
        private final int max;
        Gap(Context c, int max) { super(c); this.max = max; }
        @Override
        protected void onMeasure(int w, int h) {
            int mode = MeasureSpec.getMode(h), size = MeasureSpec.getSize(h);
            setMeasuredDimension(1, mode == MeasureSpec.EXACTLY ? Math.min(size, max) : 0);
        }
    }

    /** Adds a view with a top margin. */
    <V extends View> V add(LinearLayout parent, V v, float topDp) {
        LinearLayout.LayoutParams lp = fill();
        // Keep a fixed height the view already asked for (rules, spacers): a plain
        // View left at WRAP_CONTENT swallows all the free space as a black block.
        ViewGroup.LayoutParams own = v.getLayoutParams();
        if (own != null && own.height >= 0) lp.height = own.height;
        if (own != null && own.width == ViewGroup.LayoutParams.WRAP_CONTENT) lp.width = own.width;
        if (own instanceof LinearLayout.LayoutParams) lp.gravity = ((LinearLayout.LayoutParams) own).gravity;
        lp.topMargin = dp(topDp);
        parent.addView(v, lp);
        return v;
    }

    /** A scroll view that never shows glow, fades or animated flings. */
    ScrollView scroll() {
        ScrollView s = new ScrollView(c);
        s.setOverScrollMode(View.OVER_SCROLL_NEVER);
        s.setVerticalFadingEdgeEnabled(false);
        s.setSmoothScrollingEnabled(false);
        s.setFillViewport(true);
        s.setVerticalScrollBarEnabled(false);
        return s;
    }

    /** Wraps content in a centred column, like a printed page with margins. */
    FrameLayout page(View content, int maxWidthDp) {
        CenterColumn f = new CenterColumn(c, dp(maxWidthDp), dp(24));
        f.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        return f;
    }

    /** A frame that keeps its child no wider than a comfortable reading measure. */
    static final class CenterColumn extends FrameLayout {
        private final int max, minPad;

        CenterColumn(Context c, int max, int minPad) {
            super(c);
            this.max = max;
            this.minPad = minPad;
        }

        @Override
        protected void onMeasure(int w, int h) {
            int width = MeasureSpec.getSize(w);
            int pad = Math.max(minPad, (width - max) / 2);
            if (getPaddingLeft() != pad) setPadding(pad, getPaddingTop(), pad, getPaddingBottom());
            super.onMeasure(w, h);
        }
    }

    /**
     * E-ink "clean": flash the screen black then back, which makes most e-ink
     * controllers do a full refresh and clears ghosting.
     */
    static void cleanScreen(Activity a) {
        final View flash = new View(a);
        flash.setBackgroundColor(Color.BLACK);
        final ViewGroup root = a.findViewById(android.R.id.content);
        if (root == null) return;
        root.addView(flash, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        flash.postDelayed(() -> flash.setBackgroundColor(new Ui(a).bg), 160);
        flash.postDelayed(() -> root.removeView(flash), 320);
    }
}
