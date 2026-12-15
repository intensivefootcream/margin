package app.margin;

import android.app.admin.DeviceAdminReceiver;

/**
 * Margin's screen lock. Android lets an app lock the screen only as a "device admin";
 * this one asks for a single power, locking the screen, and nothing else. Optional:
 * off until you switch it on in Settings → Permissions or Gestures.
 */
public final class LockAdmin extends DeviceAdminReceiver {}
