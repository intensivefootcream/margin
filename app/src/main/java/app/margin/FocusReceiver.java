package app.margin;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

/** Fires when a focus timer ends: logs it, restores notifications, shows a quiet notice. */
public class FocusReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        if (Store.prefs(c).getLong("focusEnd", 0) == 0) return;
        String what = Focus.what(c);
        int minutes = Store.prefs(c).getInt("focusMinutes", 0);
        Focus.finish(c, true);
        if (c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel("focus", c.getString(R.string.focus_channel),
                NotificationManager.IMPORTANCE_DEFAULT);
        ch.setSound(null, null);
        ch.enableVibration(false);
        nm.createNotificationChannel(ch);
        PendingIntent open = PendingIntent.getActivity(c, 0,
                new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(c, "focus")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Focus session done")
                .setContentText(what + " · " + minutes + " min. Well done.")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build();
        nm.notify(2, n);
    }
}
