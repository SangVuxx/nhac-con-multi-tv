package vn.nhaccon.multitv.phone;

import android.content.Context;
import android.content.Intent;
import android.content.pm.*;
import android.provider.Telephony;
import android.telecom.TelecomManager;
import java.text.Collator;
import java.util.*;

/** Enumerates visible, launchable apps, not a general installed-package inventory. */
final class Catalog {
    static final class Item {
        final String pkg, label;
        final Policy.Group suggestion;
        Item(String pkg, String label, Policy.Group suggestion) {
            this.pkg = pkg; this.label = label; this.suggestion = suggestion;
        }
    }
    static Map<String, Item> scan(Context context) {
        PackageManager pm = context.getPackageManager();
        Set<String> protectedPackages = new HashSet<>();
        protectedPackages.add(context.getPackageName());
        try {
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)) {
                if (r.activityInfo != null) protectedPackages.add(r.activityInfo.packageName);
            }
            TelecomManager telecom = context.getSystemService(TelecomManager.class);
            if (telecom != null) protectedPackages.add(telecom.getDefaultDialerPackage());
            protectedPackages.add(Telephony.Sms.getDefaultSmsPackage(context));
            // Also protect all dialer apps, including an alternative dialer.
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:")), 0)) {
                if (r.activityInfo != null) protectedPackages.add(r.activityInfo.packageName);
            }
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("smsto:")), 0)) {
                if (r.activityInfo != null) protectedPackages.add(r.activityInfo.packageName);
            }
        } catch (RuntimeException failure) {
            // If essential roles cannot be identified, do not enable blocking.
            return Collections.emptyMap();
        }
        Map<String, Item> items = new HashMap<>();
        Intent launchable = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo r : pm.queryIntentActivities(launchable, 0)) {
            if (r.activityInfo == null || r.activityInfo.applicationInfo == null) continue;
            ApplicationInfo a = r.activityInfo.applicationInfo;
            String pkg = a.packageName;
            if (pkg == null || protectedPackages.contains(pkg) || pkg.startsWith("com.android.")
                    || pkg.equals("android") || pkg.startsWith("com.google.android.gms")) continue;
            boolean system = (a.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
            // System apps are protected by default; allow only known entertainment packages,
            // and never the protected packages above.
            if (system && !Policy.known(pkg)) continue;
            CharSequence display = a.loadLabel(pm);
            String label = display == null ? pkg : display.toString();
            items.put(pkg, new Item(pkg, label, Policy.suggest(pkg, a.category, true)));
        }
        return items;
    }
    static List<Item> sorted(Map<String, Item> items) {
        List<Item> list = new ArrayList<>(items.values());
        list.sort(Comparator.comparing((Item i) -> i.label, Collator.getInstance()).thenComparing(i -> i.pkg));
        return list;
    }
}
