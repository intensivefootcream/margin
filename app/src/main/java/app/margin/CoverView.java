package app.margin;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.View;

import java.util.Locale;

/** A book cover: the real one when Margin can find it, else a drawn paper cover. */
final class CoverView extends View {
    private final Ui ui;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private String title = "", ext = "", uri = "";
    private Bitmap cover;

    CoverView(Context c, Ui ui) {
        super(c);
        this.ui = ui;
    }

    void set(String uri, String title, String ext) {
        this.uri = uri;
        this.title = title;
        this.ext = ext;
        cover = null;
        invalidate();
        final String want = uri;
        Covers.load(getContext(), uri, ext, b -> {
            if (want.equals(this.uri)) {
                cover = b;
                invalidate();
            }
        });
    }

    @Override
    protected void onMeasure(int w, int h) {
        // Book proportions (5:7) unless the parent fixes both sides.
        int width = MeasureSpec.getSize(w);
        int height = MeasureSpec.getMode(h) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(h) : width * 7 / 5;
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        float r = ui.dp(3);
        RectF box = new RectF(0.5f, 0.5f, w - 0.5f, h - 0.5f);
        if (cover != null) {
            // Fill the frame, cropping the overflow (centre crop).
            float s = Math.max(w / (float) cover.getWidth(), h / (float) cover.getHeight());
            int cw = (int) (w / s), ch = (int) (h / s);
            int x = (cover.getWidth() - cw) / 2, y = (cover.getHeight() - ch) / 2;
            c.save();
            android.graphics.Path clip = new android.graphics.Path();
            clip.addRoundRect(box, r, r, android.graphics.Path.Direction.CW);
            c.clipPath(clip);
            c.drawBitmap(cover, new Rect(x, y, x + cw, y + ch), new Rect(0, 0, w, h), paint);
            c.restore();
        } else {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(ui.ink ? 0xFF161616 : 0xFFF6F3EC);
            c.drawRoundRect(box, r, r, paint);
            // A margin rule, like the app icon.
            paint.setColor(ui.accent);
            c.drawRect(w * 0.14f, h * 0.08f, w * 0.14f + Math.max(2, ui.dp(1.5f)), h * 0.92f, paint);
            int pad = (int) (w * 0.24f);
            if (w < ui.dp(64)) {
                // Too small for words: a few ruled lines, like a fresh notebook page.
                paint.setColor(ui.ink ? 0xFF5A5A5A : 0xFFB8B2A6);
                float lh = Math.max(1, ui.dp(1));
                for (int i = 0; i < 4; i++) {
                    float y = h * (0.22f + i * 0.12f);
                    float end = i == 3 ? w * 0.6f : w * 0.84f;
                    c.drawRect(pad, y, end, y + lh, paint);
                }
            } else {
            text.setColor(ui.fg);
            text.setTypeface(ui.serif);
            int tw = Math.max(1, w - pad - (int) (w * 0.1f));
            float size = Math.max(ui.dp(8), w / 8.5f);
            text.setTextSize(size);
            // Shrink until the longest word fits, so small covers never split a word.
            String longest = "";
            for (String word : title.split("\\s+")) if (word.length() > longest.length()) longest = word;
            while (size > ui.dp(6) && text.measureText(longest) > tw) {
                size *= 0.92f;
                text.setTextSize(size);
            }
            StaticLayout l = StaticLayout.Builder.obtain(title, 0, title.length(), text, tw)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).setMaxLines(5)
                    .setEllipsize(android.text.TextUtils.TruncateAt.END).setLineSpacing(0, 1.05f).build();
            c.save();
            c.translate(pad, h * 0.14f);
            l.draw(c);
            c.restore();
            text.setTypeface(ui.sansBold);
            text.setTextSize(Math.max(ui.dp(7), w / 14f));
            text.setColor(ui.muted);
            text.setLetterSpacing(0.12f);
            c.drawText(ext.toUpperCase(Locale.ROOT), pad, h * 0.9f, text);
            text.setLetterSpacing(0);
            }
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1, ui.dp(1)));
        paint.setColor(ui.fg);
        c.drawRoundRect(box, r, r, paint);
        paint.setStyle(Paint.Style.FILL);
    }
}
