package vn.nhaccon.multitv.phone;

import java.time.LocalDate;
import java.util.*;

/** Usage is attributed once to the confirmed group at the time of measurement.
 * Separate dates are never merged and changing a quota does not erase history. */
public final class Ledger {
    public static final int DAYS = 7;
    public static final long MAX_TICK_MS = 4000;
    public static final int MAX_APPS = 150;
    static final long MAX_DAY_MS = 86_400_000;
    public static final class Day {
        final EnumMap<Policy.Group, Long> groups = new EnumMap<>(Policy.Group.class);
        final Map<String, Long> apps = new HashMap<>();
        public long group(Policy.Group group) { return groups.getOrDefault(group, 0L); }
        public long app(String pkg) { return apps.getOrDefault(pkg, 0L); }
        public Map<String, Long> apps() { return Collections.unmodifiableMap(apps); }
        public long total() {
            long sum = 0;
            for (Long v : groups.values()) sum += v;
            return sum;
        }
        void add(String pkg, Policy.Group group, long duration) {
            long accepted = Math.min(Math.max(0, MAX_DAY_MS - total()), duration);
            if (accepted == 0) return;
            groups.put(group, group(group) + accepted);
            String key = apps.containsKey(pkg) || apps.size() < MAX_APPS ? pkg : "_other";
            apps.put(key, app(key) + accepted);
        }
    }
    final TreeMap<LocalDate, Day> days = new TreeMap<>();

    public Day day(LocalDate date) { return days.getOrDefault(date, new Day()); }
    public void prune(LocalDate today) {
        days.headMap(today.minusDays(DAYS - 1), false).clear();
        // A local clock change must not grow the store indefinitely.
        while (days.size() > DAYS) days.pollFirstEntry();
    }
    public void record(LocalDate date, String pkg, Policy.Rule rule, long elapsedMillis) {
        if (pkg == null || rule == null || elapsedMillis <= 0) return;
        if (elapsedMillis > MAX_TICK_MS) return; // gaps after process/screen suspend are not usage
        days.computeIfAbsent(date, k -> new Day()).add(pkg, rule.group, elapsedMillis);
        prune(date);
    }
    public void clear() { days.clear(); }
    /** Pure measurement rule: only the same foreground app in two consecutive observations,
     * same local date, while both observations are unlocked and interactive. */
    public static long tick(String previous, String current, LocalDate previousDay, LocalDate currentDay,
                            boolean previousActive, boolean active, long elapsedMillis) {
        return previous != null && previous.equals(current) && currentDay.equals(previousDay)
                && previousActive && active && elapsedMillis > 0 && elapsedMillis <= MAX_TICK_MS ? elapsedMillis : 0;
    }
}
