package app.margin;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;

/**
 * Margin's helper. Android only lets an accessibility service lock the tablet or open
 * notifications, quick settings and recent apps. This one does only that, when you
 * make a gesture on a Margin page. It reads nothing on the screen and sends nothing.
 */
public final class Helper extends AccessibilityService {
    static volatile Helper running;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        running = this;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {}

    @Override
    public void onInterrupt() {}

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        running = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        running = null;
        super.onDestroy();
    }
}
