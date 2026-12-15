package app.margin;

import android.annotation.SuppressLint;
import android.app.admin.DevicePolicyManager;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.EditText;

/**
 * Finger gestures on Margin's pages, and the pen's button. Each gesture can be
 * switched off or given another action in Settings → Gestures.
 *
 * Only fingers make gestures: the pen writes. Gestures only watch touches,
 * they never take them away from buttons, lists or writing pads.
 */
final class Gestures {
    private Gestures() {}

    // The gestures, their names and the action each one starts with.
    static final String TAP2 = "tap2", HOLD = "hold", DOWN = "down", UP = "up", TWO = "two", PEN2 = "pen2";
    static final String[] ALL = {TAP2, PEN2, DOWN, UP, TWO, HOLD};

    static String name(String g) {
        switch (g) {
            case TAP2: return "Double-tap empty space";
            case PEN2: return "Pen button, press twice";
            case DOWN: return "Swipe down";
            case UP: return "Swipe up";
            case TWO: return "Tap with two fingers";
            case HOLD: return "Press and hold empty space";
            default: return g;
        }
    }

    static String hint(String g) {
        switch (g) {
            case TAP2: return "Anywhere on a Margin page that isn't a button.";
            case PEN2: return "The button on the side of the pen, while Margin is on screen.";
            case DOWN: return "One finger, from the middle of the page.";
            case UP: return "One finger, from the middle of the page.";
            case TWO: return "Both fingers at once, then lift.";
            case HOLD: return "Hold a finger still on empty space.";
            default: return "";
        }
    }

    static String defaultAction(String g) {
        switch (g) {
            case TAP2: return "lock";
            case PEN2: return "handwrite";
            case DOWN: return "notifications";
            case UP: return "apps";
            case TWO: return "clean";
            default: return "none";
        }
    }

    // The actions.
    static final String[] ACTIONS = {"none", "lock", "clean", "notifications", "quick",
            "handwrite", "notebook", "task", "note", "home", "read", "write", "focus", "ask", "apps", "settings"};

    static String label(Context c, String a) {
        if (a.startsWith("app:")) return Apps.label(c, a.substring(4));
        switch (a) {
            case "none": return "Nothing";
            case "lock": return "Lock the tablet";
            case "clean": return "Clean the screen";
            case "notifications": return "Notifications";
            case "quick": return "Quick settings";
            case "recents": return "Recent apps";
            case "screenshot": return "Screenshot";
            case "handwrite": return "Journal (write by hand)";
            case "notebook": return "Notebook (Boox Notes)";
            case "task": return "New task";
            case "note": return "Quick note";
            case "home": return "Home page";
            case "read": return "Library";
            case "write": return "Notes";
            case "focus": return "Focus";
            case "ask": return "Ask";
            case "apps": return "Apps";
            case "settings": return "Settings";
            default: return a;
        }
    }

    /** Locking needs Margin's screen-lock permission (a device admin that can only lock). */
    static boolean needsHelper(String a) { return "lock".equals(a); }

    static String action(Context c, String g) {
        String a = Store.prefs(c).getString("gesture_" + g, defaultAction(g));
        // Recent apps and screenshots needed the accessibility helper, which is gone.
        if ("recents".equals(a) || "screenshot".equals(a)) return "none";
        return a;
    }

    static void set(Context c, String g, String a) {
        Store.prefs(c).edit().putString("gesture_" + g, a).apply();
    }

    /** Any gesture set to lock the tablet? */
    static boolean helperWanted(Context c) {
        for (String g : ALL) if (needsHelper(action(c, g))) return true;
        return false;
    }

    // ---- screen lock: a device admin with one power, "lock the screen" ---------------

    static ComponentName admin(Context c) { return new ComponentName(c, LockAdmin.class); }

    static boolean helperOn(Context c) {
        DevicePolicyManager dpm = c.getSystemService(DevicePolicyManager.class);
        return dpm != null && dpm.isAdminActive(admin(c));
    }

    /** Asks Android to let Margin lock the screen (or shows where to switch it off). */
    static void openHelperSettings(Activity a) {
        if (helperOn(a)) {
            try { a.startActivity(new Intent().setClassName("com.android.settings", "com.android.settings.DeviceAdminSettings")); return; }
            catch (Exception ignored) {}
            try { a.startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS)); } catch (Exception ignored) {}
            return;
        }
        try {
            a.startActivity(new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                    .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin(a))
                    .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            "Lets a double-tap on Margin lock the screen. Margin can do nothing else with this."));
        } catch (Exception ignored) {}
    }

    static void openAppInfo(Activity a) {
        try {
            a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:" + a.getPackageName())));
        } catch (Exception ignored) {}
    }

    /** Locks the screen or pulls down a system panel. False when Android doesn't allow it. */
    @SuppressLint("WrongConstant")
    static boolean system(Context c, String a) {
        try {
            switch (a) {
                case "lock": {
                    if (!helperOn(c)) return false;
                    c.getSystemService(DevicePolicyManager.class).lockNow();
                    return true;
                }
                case "notifications":
                case "quick": {
                    // The same call launchers use to pull the shade down (needs EXPAND_STATUS_BAR).
                    Object sb = c.getSystemService("statusbar");
                    java.lang.reflect.Method m = sb.getClass().getMethod(
                            "notifications".equals(a) ? "expandNotificationsPanel" : "expandSettingsPanel");
                    m.invoke(sb);
                    return true;
                }
                default:
                    return false;
            }
        } catch (Throwable e) {
            return false;
        }
    }

    // ---- watching touches -----------------------------------------------------

    interface Listener { void gesture(String g); }

    /**
     * Feed it every touch, key and hover event of the page. It never consumes them;
     * it tells the listener when a gesture is complete.
     */
    static final class Watcher {
        private final Activity a;
        private final Listener l;
        private final int slop, doubleSlop, swipe, edge;
        private final long tapTime = 300, doubleGap = ViewConfiguration.getDoubleTapTimeout() + 80;
        private final long holdTime = ViewConfiguration.getLongPressTimeout() + 150;

        private float downX, downY, lastTapX, lastTapY;
        private long downAt, lastTapAt;
        private boolean finger, moved, multi, twoOk, swiped;
        private long twoAt;
        private final float[] twoStart = new float[4];
        private int buttons;
        private long penAt;
        private final Runnable hold;

        Watcher(Activity a, Listener l) {
            this.a = a;
            this.l = l;
            ViewConfiguration vc = ViewConfiguration.get(a);
            float d = a.getResources().getDisplayMetrics().density;
            slop = vc.getScaledTouchSlop() * 2;
            doubleSlop = (int) (60 * d);
            swipe = (int) (110 * d);
            edge = (int) (36 * d);
            hold = () -> {
                if (finger && !moved && !multi && empty(downX, downY)) l.gesture(HOLD);
            };
        }

        void touch(MotionEvent e) {
            pen(e);
            View root = a.getWindow().getDecorView();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    downX = e.getRawX();
                    downY = e.getRawY();
                    downAt = e.getEventTime();
                    finger = e.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER || e.getToolType(0) == MotionEvent.TOOL_TYPE_UNKNOWN;
                    moved = multi = twoOk = swiped = false;
                    root.removeCallbacks(hold);
                    if (finger && !holdOff(a)) root.postDelayed(hold, holdTime);
                    break;
                }
                case MotionEvent.ACTION_POINTER_DOWN: {
                    root.removeCallbacks(hold);
                    if (!multi && e.getPointerCount() == 2 && finger && e.getEventTime() - downAt < 200) {
                        twoOk = true;
                        twoAt = e.getEventTime();
                        twoStart[0] = e.getX(0); twoStart[1] = e.getY(0);
                        twoStart[2] = e.getX(1); twoStart[3] = e.getY(1);
                    } else twoOk = false;
                    multi = true;
                    break;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (Math.abs(e.getRawX() - downX) > slop || Math.abs(e.getRawY() - downY) > slop) {
                        moved = true;
                        root.removeCallbacks(hold);
                    }
                    if (twoOk && e.getPointerCount() >= 2) {
                        for (int i = 0; i < 2; i++) {
                            if (Math.abs(e.getX(i) - twoStart[i * 2]) > slop || Math.abs(e.getY(i) - twoStart[i * 2 + 1]) > slop) twoOk = false;
                        }
                    }
                    break;
                }
                case MotionEvent.ACTION_POINTER_UP: {
                    if (twoOk && e.getEventTime() - twoAt < 400) {
                        twoOk = false;
                        swiped = true; // the rest of this touch is done
                        l.gesture(TWO);
                    }
                    twoOk = false;
                    break;
                }
                case MotionEvent.ACTION_UP: {
                    root.removeCallbacks(hold);
                    if (!finger || multi || swiped) break;
                    float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                    long t = e.getEventTime() - downAt;
                    int h = root.getHeight();
                    if (t < 700 && Math.abs(dy) > swipe && Math.abs(dy) > 2 * Math.abs(dx)
                            && downY > edge && downY < h - edge) {
                        String g = dy > 0 ? DOWN : UP;
                        if (!scrolls(downX, downY, dy > 0 ? -1 : 1)) l.gesture(g);
                        lastTapAt = 0;
                        break;
                    }
                    if (!moved && t < tapTime) {
                        long now = e.getEventTime();
                        if (lastTapAt > 0 && now - lastTapAt < doubleGap
                                && Math.abs(e.getRawX() - lastTapX) < doubleSlop && Math.abs(e.getRawY() - lastTapY) < doubleSlop) {
                            lastTapAt = 0;
                            if (empty(e.getRawX(), e.getRawY())) l.gesture(TAP2);
                        } else {
                            lastTapAt = now;
                            lastTapX = e.getRawX();
                            lastTapY = e.getRawY();
                        }
                    } else lastTapAt = 0;
                    break;
                }
                case MotionEvent.ACTION_CANCEL:
                    root.removeCallbacks(hold);
                    lastTapAt = 0;
                    break;
                default:
                    break;
            }
        }

        /** Hover and button events of the pen. */
        void hover(MotionEvent e) { pen(e); }

        /** Pens that report their button as a key (Android 14+). */
        boolean key(KeyEvent e) {
            int k = e.getKeyCode();
            // KEYCODE_STYLUS_BUTTON_PRIMARY, _SECONDARY, _TERTIARY, _TAIL
            if (k < 308 || k > 311) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) press();
            return true;
        }

        private void pen(MotionEvent e) {
            int b = e.getButtonState() & (MotionEvent.BUTTON_STYLUS_PRIMARY | MotionEvent.BUTTON_STYLUS_SECONDARY);
            if (b != 0 && buttons == 0) press();
            buttons = b;
        }

        private void press() {
            long now = SystemClock.uptimeMillis();
            if (penAt > 0 && now - penAt < 500) {
                penAt = 0;
                l.gesture(PEN2);
            } else penAt = now;
        }

        private static boolean holdOff(Context c) { return "none".equals(action(c, HOLD)); }

        /** True when nothing you can press, type in or write on is under this point. */
        private boolean empty(float rawX, float rawY) {
            View root = a.findViewById(android.R.id.content);
            return root != null && !busy(root, rawX, rawY);
        }

        private boolean busy(View v, float x, float y) {
            if (v.getVisibility() != View.VISIBLE || !inside(v, x, y)) return false;
            if (v.isClickable() || v.isLongClickable() || v instanceof EditText
                    || v instanceof Ink.Pad || v instanceof PenJournal.Page) return true;
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = g.getChildCount() - 1; i >= 0; i--) if (busy(g.getChildAt(i), x, y)) return true;
            }
            return false;
        }

        /** True when a list under this point can still scroll that way (the swipe is the list's). */
        private boolean scrolls(float x, float y, int dir) {
            View root = a.findViewById(android.R.id.content);
            return root != null && scrolls(root, x, y, dir);
        }

        private boolean scrolls(View v, float x, float y, int dir) {
            if (v.getVisibility() != View.VISIBLE || !inside(v, x, y)) return false;
            if (v.canScrollVertically(dir)) return true;
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) if (scrolls(g.getChildAt(i), x, y, dir)) return true;
            }
            return false;
        }

        private static boolean inside(View v, float x, float y) {
            int[] at = new int[2];
            v.getLocationOnScreen(at);
            return x >= at[0] && x < at[0] + v.getWidth() && y >= at[1] && y < at[1] + v.getHeight();
        }
    }

}
