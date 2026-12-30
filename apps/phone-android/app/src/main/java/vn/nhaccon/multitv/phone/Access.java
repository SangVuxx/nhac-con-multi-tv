package vn.nhaccon.multitv.phone;
import android.app.AppOpsManager;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Process;
import android.provider.Settings;
final class Access {
    @SuppressWarnings("deprecation")
    static boolean usage(Context c) {
        AppOpsManager ops = c.getSystemService(AppOpsManager.class);
        try {
            return ops != null && ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(), c.getPackageName()) == AppOpsManager.MODE_ALLOWED;
        } catch (RuntimeException ignored) { return false; }
    }
    static boolean notification(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        return nm != null && nm.areNotificationsEnabled();
    }
    static boolean ready(Context c) { return usage(c) && Settings.canDrawOverlays(c) && notification(c); }
}
