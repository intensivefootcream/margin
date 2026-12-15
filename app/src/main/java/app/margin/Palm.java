package app.margin;

import android.app.Dialog;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.Window;

/**
 * Palm rejection. While the pen is near the screen (hovering or writing, and for a
 * moment after), a hand resting on the glass is ignored: no taps, no swipes, no
 * closed dialogs. A touch far bigger than a fingertip is ignored at any time.
 */
final class Palm {
    private Palm() {}

    private static volatile long penAt;
    /** Finger touches stay ignored this long after the pen was last seen. */
    private static final long QUIET_MS = 800;

    /** Feed it every touch and hover event. */
    static void saw(MotionEvent e) {
        for (int i = 0; i < e.getPointerCount(); i++) {
            int t = e.getToolType(i);
            if (t == MotionEvent.TOOL_TYPE_STYLUS || t == MotionEvent.TOOL_TYPE_ERASER) {
                penAt = SystemClock.uptimeMillis();
                return;
            }
        }
    }

    static boolean penNear() { return SystemClock.uptimeMillis() - penAt < QUIET_MS; }

    /** A stream that starts like this is a palm: a finger while the pen is near, or a very large touch. */
    static boolean isPalm(MotionEvent e) {
        int t = e.getToolType(0);
        if (t == MotionEvent.TOOL_TYPE_STYLUS || t == MotionEvent.TOOL_TYPE_ERASER) return false;
        if (penNear()) return true;
        // Bigger than about 2 cm across: a hand, not a fingertip (when the screen reports size).
        float dpi = android.content.res.Resources.getSystem().getDisplayMetrics().xdpi;
        return dpi > 0 && e.getTouchMajor() / dpi * 25.4f > 20f;
    }

    /**
     * Remembers, per window and per input device, whether the current finger stream is
     * being ignored. (The pen and the touch glass are separate devices, so a pen stroke
     * that starts while a palm rests still gets through.)
     */
    static final class Filter {
        private final java.util.Set<Integer> dropping = new java.util.HashSet<>();

        /** True when the event must not reach the views. */
        boolean drop(MotionEvent e) {
            saw(e);
            int a = e.getActionMasked();
            Integer dev = e.getDeviceId();
            if (a == MotionEvent.ACTION_DOWN) {
                if (isPalm(e)) dropping.add(dev);
                else dropping.remove(dev);
            }
            boolean d = dropping.contains(dev);
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) dropping.remove(dev);
            return d;
        }
    }

    /** Makes a dialog ignore palms: its buttons can't be pressed and it can't be closed by a resting hand. */
    static void guard(Dialog d) {
        Window w = d.getWindow();
        if (w == null) return;
        d.setCanceledOnTouchOutside(false);
        Window.Callback cb = w.getCallback();
        Filter f = new Filter();
        Window.Callback proxy = (Window.Callback) java.lang.reflect.Proxy.newProxyInstance(
                Window.Callback.class.getClassLoader(), new Class<?>[]{Window.Callback.class}, (o, m, args) -> {
                    String n = m.getName();
                    if ("dispatchTouchEvent".equals(n) && args != null && args[0] instanceof MotionEvent
                            && f.drop((MotionEvent) args[0])) return true;
                    if ("dispatchGenericMotionEvent".equals(n) && args != null && args[0] instanceof MotionEvent)
                        saw((MotionEvent) args[0]);
                    try {
                        return m.invoke(cb, args);
                    } catch (java.lang.reflect.InvocationTargetException ex) {
                        throw ex.getCause();
                    }
                });
        w.setCallback(proxy);
    }
}
