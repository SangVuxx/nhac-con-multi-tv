package vn.nhaccon.multitv.phone;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;

/** The monitor starts from a fresh observation. Only foreground/resume and
 * background/pause events are inspected; no notification or content access. */
final class ForegroundTracker {
    private long cursor, since;
    private String current;
    void reset(long wall) { cursor = wall; since = wall; current = null; }
    String observe(UsageStatsManager usage, long wall) {
        if (usage == null) { reset(wall); return null; }
        if (cursor == 0 || wall < cursor || wall - cursor > 10_000) reset(wall - 1000);
        UsageEvents events = usage.queryEvents(Math.max(since, cursor - 2000), wall);
        if (events == null) { reset(wall); return null; }
        UsageEvents.Event event = new UsageEvents.Event();
        while (events.hasNextEvent()) {
            events.getNextEvent(event);
            int type = event.getEventType();
            String pkg = event.getPackageName();
            if (type == UsageEvents.Event.MOVE_TO_FOREGROUND) current = pkg;
            else if (type == UsageEvents.Event.MOVE_TO_BACKGROUND && pkg != null && pkg.equals(current)) current = null;
        }
        cursor = wall;
        return current;
    }
}
