package vn.nhaccon.multitv.tv.control;

/** Date-scoped usage fields, separate from rule configuration. All state is TV-authoritative. */
public final class DailyState {
    public final String localDate;
    public final int limitMinutes, bonusMinutes;
    public final long usedMs, sessionUsedMs, lastViewedMs, restUntilMs;
    public final boolean freeToday, manualLock;

    public DailyState(String localDate, int limitMinutes, int bonusMinutes, long usedMs,
                      boolean freeToday, boolean manualLock, long sessionUsedMs, long lastViewedMs, long restUntilMs) {
        this.localDate = DailyCommand.validDate(localDate);
        if (limitMinutes < 0 || limitMinutes > 360 || limitMinutes % 15 != 0
            || bonusMinutes < 0 || usedMs < 0 || sessionUsedMs < 0 || lastViewedMs < 0 || restUntilMs < 0)
            throw new IllegalArgumentException("Invalid daily state");
        this.limitMinutes = limitMinutes; this.bonusMinutes = bonusMinutes; this.usedMs = usedMs;
        this.freeToday = freeToday; this.manualLock = manualLock;
        this.sessionUsedMs = sessionUsedMs; this.lastViewedMs = lastViewedMs; this.restUntilMs = restUntilMs;
    }

    public DailyState apply(DailyCommand c) {
        if (!localDate.equals(c.targetDate)) throw new IllegalArgumentException("Wrong daily state");
        switch (c.type) {
            case GRANT_MINUTES:
                // Same behavior as upstream Store.grant: add from consumed time if today's quota was exceeded.
                long rounded = usedMs / 60_000L + (usedMs % 60_000L == 0 ? 0 : 1);
                long next = Math.max(bonusMinutes, rounded - limitMinutes) + c.minutes;
                if (next > Integer.MAX_VALUE - 360) throw new IllegalStateException("Unsafe bonus overflow");
                return copy((int) next, usedMs, freeToday, manualLock, sessionUsedMs, lastViewedMs, restUntilMs);
            case FREE_TODAY: return copy(bonusMinutes, usedMs, true, manualLock, sessionUsedMs, lastViewedMs, restUntilMs);
            case SET_MANUAL_LOCK: return copy(bonusMinutes, usedMs, freeToday, c.enabled, sessionUsedMs, lastViewedMs, restUntilMs);
            case RESET_TODAY: return copy(bonusMinutes, 0, freeToday, manualLock, sessionUsedMs, lastViewedMs, restUntilMs);
            case END_BREAK: return copy(bonusMinutes, usedMs, freeToday, manualLock, 0, 0, 0);
            default: throw new AssertionError("Unhandled action");
        }
    }

    public Long remainingMs() {
        // null is unlimited, not zero (which means expired).
        return freeToday || limitMinutes == 0 ? null : Math.max(0L, ((long)limitMinutes + bonusMinutes) * 60_000L - usedMs);
    }

    private DailyState copy(int bonus, long used, boolean free, boolean manual, long session, long last, long rest) {
        return new DailyState(localDate, limitMinutes, bonus, used, free, manual, session, last, rest);
    }
}
