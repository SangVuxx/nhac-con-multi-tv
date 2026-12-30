package vn.nhaccon.multitv.phone;

import android.app.*;
import android.app.usage.UsageStatsManager;
import android.content.*;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.time.LocalDate;
import java.util.*;

public final class PhoneGuardService extends Service {
    private static final String CHANNEL = "visible_usage";
    private static final String STOP = "vn.nhaccon.multitv.phone.STOP";
    private static final int NOTIFICATION = 31;
    static volatile boolean running;
    static String noticePackage;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ForegroundTracker tracker = new ForegroundTracker();
    private PhoneStore store;
    private WindowManager wm;
    private View overlay;
    private String blockedPkg;
    private String previousPkg;
    private Policy.Rule previousRule;
    private LocalDate previousDay;
    private boolean previousActive;
    private long previousElapsed;
    private long lastCatalog;
    private Map<String, Catalog.Item> catalog = Collections.emptyMap();

    @Override public void onCreate() {
        super.onCreate();
        store = PhoneStore.get(this);
        wm = getSystemService(WindowManager.class);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Giới hạn ứng dụng đang hoạt động", NotificationManager.IMPORTANCE_LOW));
    }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (!Access.ready(this)) { stopSelf(); return START_NOT_STICKY; }
        try {
            Notification notification = notification(this);
            startForeground(NOTIFICATION, notification);
        } catch (RuntimeException denied) { stopSelf(); return START_NOT_STICKY; }
        if (!running) {
            running = true;
            tracker.reset(System.currentTimeMillis() - 1000);
            handler.post(tick);
        }
        return START_NOT_STICKY;
    }
    private static Notification notification(Context c) {
        PendingIntent open=PendingIntent.getActivity(c,0,new Intent(c,MainActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(c,1,new Intent(c,PhoneGuardService.class).setAction(STOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(c,CHANNEL).setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("Nhắc Con Phone đang hoạt động")
                .setContentText(PhoneLan.enabled()?PhoneLan.status()+" · Nhấn để quản lý phiên":"Chỉ đo thời gian ứng dụng đã xác nhận")
                .setContentIntent(open).setOngoing(true).addAction(new Notification.Action.Builder(null,"Dừng",stop).build()).build();
    }
    @android.annotation.SuppressLint("MissingPermission") // Access.ready requires notifications, and this is an already running FGS.
    static void connectionChanged(Context c) {
        if(!running)return;
        try{NotificationManager nm=c.getSystemService(NotificationManager.class);if(nm!=null)nm.notify(NOTIFICATION,notification(c));}
        catch(RuntimeException ignored){}
    }
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            if (!Access.ready(PhoneGuardService.this)) { removeOverlay(); stopSelf(); return; }
            try { observe(); }
            catch (RuntimeException unavailable) {
                // Never leave an overlay blocking the device when the detector is unreliable.
                removeOverlay();
                tracker.reset(System.currentTimeMillis());
                previousPkg = null; previousRule = null; previousActive = false;
            }
            handler.postDelayed(this, 2000);
        }
    };
    private void observe() {
        long elapsed = SystemClock.elapsedRealtime(), wall = System.currentTimeMillis();
        LocalDate day = LocalDate.now();
        if (previousDay == null || !day.equals(previousDay)) store.prune();
        if (lastCatalog == 0 || elapsed - lastCatalog >= 10_000) {
            catalog = Catalog.scan(this); lastCatalog = elapsed;
        }
        PowerManager power = getSystemService(PowerManager.class);
        KeyguardManager keyguard = getSystemService(KeyguardManager.class);
        boolean active = power != null && power.isInteractive() && keyguard != null && !keyguard.isKeyguardLocked();
        String pkg = null;
        if (active) pkg = tracker.observe(getSystemService(UsageStatsManager.class), wall);
        else tracker.reset(wall);
        Catalog.Item item = pkg == null ? null : catalog.get(pkg);
        Policy.Rule rule = item == null ? null : store.rule(pkg);
        boolean sameRule = rule != null && previousRule != null && rule.group == previousRule.group
                && rule.appMinutes == previousRule.appMinutes;
        long counted = sameRule && blockedPkg == null && store.remaining(day, pkg, rule) > 0
                ? Ledger.tick(previousPkg, pkg, previousDay, day, previousActive, active, elapsed - previousElapsed) : 0;
        if (counted > 0) store.record(day, pkg, rule, counted);
        previousPkg = pkg; previousRule = rule; previousDay = day;
        previousActive = active; previousElapsed = elapsed;
        if (active && rule != null && store.remaining(day, pkg, rule) == 0) {
            // Refresh essential-role exclusions immediately before blocking.
            if ((pkg.equals(blockedPkg) ? catalog : Catalog.scan(this)).containsKey(pkg)) showOverlay(pkg, item.label, rule.group);
            else removeOverlay();
        } else removeOverlay();
    }
    private void showOverlay(String pkg, String label, Policy.Group group) {
        if (pkg.equals(blockedPkg) && overlay != null) return;
        removeOverlay();
        try {
            LinearLayout panel = new LinearLayout(this);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setGravity(Gravity.CENTER);
            panel.setPadding(dp(28), dp(20), dp(28), dp(20));
            panel.setBackgroundColor(Color.rgb(246, 248, 252));
            TextView title = new TextView(this);
            title.setText("Đã hết thời gian");
            title.setTextSize(28); title.setGravity(Gravity.CENTER); title.setTextColor(Color.rgb(25, 43, 78));
            TextView detail = new TextView(this);
            detail.setText(label + "\n" + group.label + " đã hết hạn mức hôm nay.\nBạn vẫn có thể dùng các ứng dụng thiết yếu.");
            detail.setTextSize(17); detail.setGravity(Gravity.CENTER); detail.setPadding(0, dp(16), 0, dp(20));
            Button home = new Button(this); home.setText("Về màn hình chính");
            home.setOnClickListener(v -> {
                // Keep the notice until a foreground switch is observed. If the OEM
                // rejects the launch, the system navigation bar remains available.
                try { startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
                catch (RuntimeException ignored) { Toast.makeText(this, "Dùng nút Home của Android", Toast.LENGTH_SHORT).show(); }
            });
            panel.addView(title); panel.addView(detail); panel.addView(home);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.OPAQUE);
            wm.addView(panel, lp); overlay = panel; blockedPkg = pkg; noticePackage = pkg;
        } catch (RuntimeException denied) { removeOverlay(); }
    }
    private int dp(int value) { return (int)(value * getResources().getDisplayMetrics().density + .5f); }
    private void removeOverlay() {
        if (overlay != null) {
            try { wm.removeViewImmediate(overlay); } catch (RuntimeException ignored) { }
        }
        overlay = null; blockedPkg = null; noticePackage = null;
    }
    @Override public void onDestroy() {
        running = false; PhoneLan.stop(); handler.removeCallbacksAndMessages(null); removeOverlay();
        stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
