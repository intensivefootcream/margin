package app.margin;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * A list that turns pages instead of scrolling: scrolling smears on e-ink,
 * pages don't. As many rows as fit, then "‹ 2 / 5 ›". Swipe sideways, tap the
 * arrows or use page keys to turn.
 */
final class Pager<T> extends LinearLayout {
    interface Binder<T> { View row(T item); }

    private final Ui ui;
    private int rowHeight;
    private final LinearLayout body;
    private final TextView prev, next, info;
    private List<T> items = new ArrayList<>();
    private Binder<T> binder;
    private int page = 0, perPage = 0, fixedRows = 0;
    private CharSequence empty = "Nothing here yet.";
    private float downX, downY;

    Pager(Context c, Ui ui, float rowHeightDp) {
        super(c);
        this.ui = ui;
        this.rowHeight = Math.max(1, ui.dp(rowHeightDp * Math.max(1f, ui.scale)));
        setOrientation(VERTICAL);
        body = new LinearLayout(c) {
            @Override
            protected void onSizeChanged(int w, int h, int ow, int oh) {
                super.onSizeChanged(w, h, ow, oh);
                int n;
                if (fixedRows > 0) {
                    // A set number of rows that share the height (a grid of 12 books).
                    n = fixedRows;
                    rowHeight = Math.max(1, h / fixedRows);
                    post(Pager.this::render);
                } else n = Math.max(1, h / rowHeight);
                if (n != perPage) {
                    perPage = n;
                    post(Pager.this::render);
                }
            }
        };
        body.setOrientation(VERTICAL);
        addView(body, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout foot = ui.row();
        foot.setGravity(Gravity.CENTER);
        prev = ui.text("‹  Previous", 15, ui.sansBold, ui.fg);
        next = ui.text("Next  ›", 15, ui.sansBold, ui.fg);
        info = ui.meta("");
        info.setGravity(Gravity.CENTER);
        for (TextView t : new TextView[]{prev, next}) {
            t.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
            t.setGravity(Gravity.CENTER);
            ui.press(t);
        }
        prev.setOnClickListener(v -> turn(-1));
        next.setOnClickListener(v -> turn(1));
        foot.addView(prev, Ui.weight(1));
        foot.addView(info, Ui.weight(1));
        foot.addView(next, Ui.weight(1));
        addView(ui.rule(1));
        addView(foot, Ui.fill());
    }

    void setEmpty(CharSequence s) { empty = s; }

    /** Always this many rows a page, sharing the height. */
    void setFixedRows(int n) {
        fixedRows = n;
        perPage = 0;
        requestLayout();
    }

    /** Fixed height of one row, in pixels (for grids whose rows depend on the width). */
    void setRowHeight(int px) {
        rowHeight = Math.max(1, px);
        perPage = 0;
        requestLayout();
    }

    void set(List<T> list, Binder<T> b) {
        items = list == null ? new ArrayList<>() : list;
        binder = b;
        render();
    }

    void reset() { page = 0; }

    boolean turn(int dir) {
        int pages = pages();
        int np = Math.max(0, Math.min(pages - 1, page + dir));
        if (np == page) return false;
        page = np;
        render();
        return true;
    }

    /** Jumps to the page that holds an item. */
    void showItem(int index) {
        if (perPage <= 0) return;
        page = index / perPage;
        render();
    }

    private int pages() { return perPage <= 0 ? 1 : Math.max(1, (items.size() + perPage - 1) / perPage); }

    private void render() {
        body.removeAllViews();
        if (perPage <= 0 || binder == null) return;
        int pages = pages();
        if (page >= pages) page = pages - 1;
        if (items.isEmpty()) {
            TextView t = ui.body(empty);
            t.setTextColor(ui.muted);
            t.setPadding(0, ui.dp(24), 0, 0);
            body.addView(t, Ui.fill());
        }
        int from = page * perPage, to = Math.min(items.size(), from + perPage);
        for (int i = from; i < to; i++) {
            View row = binder.row(items.get(i));
            body.addView(row, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowHeight));
        }
        info.setText(items.isEmpty() ? "" : (page + 1) + " / " + pages);
        prev.setVisibility(page > 0 ? VISIBLE : INVISIBLE);
        next.setVisibility(page < pages - 1 ? VISIBLE : INVISIBLE);
    }

    // Sideways swipe turns the page, without stealing taps from the rows.
    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                break;
            case MotionEvent.ACTION_MOVE:
                float dx = e.getX() - downX, dy = e.getY() - downY;
                if (Math.abs(dx) > ui.dp(48) && Math.abs(dx) > 2 * Math.abs(dy)) return true;
                break;
        }
        return false;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            float dx = e.getX() - downX;
            if (Math.abs(dx) > ui.dp(48)) turn(dx < 0 ? 1 : -1);
        }
        return true;
    }
}
