package vn.nhaccon.multitv.tv.control;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;

/** Typed portion of wire contract v1 for date-scoped TV actions only.
 * Transport decoding must independently validate the full wire schema.
 */
public final class DailyCommand {
    public enum Type { GRANT_MINUTES, FREE_TODAY, SET_MANUAL_LOCK, RESET_TODAY, END_BREAK }

    private static final long MAX_STAMP = 253402300799L;
    public final String deviceId, commandId, targetDate;
    public final long issuedAt, expiresAt;
    public final Type type;
    public final Integer minutes;
    public final Boolean enabled;

    public DailyCommand(String deviceId, String commandId, long issuedAt, long expiresAt,
                        String targetDate, Type type, Integer minutes, Boolean enabled) {
        this.deviceId = canonicalUuid(deviceId);
        this.commandId = canonicalUuid(commandId);
        if (issuedAt < 0 || issuedAt > MAX_STAMP || expiresAt < 0 || expiresAt > MAX_STAMP)
            throw new IllegalArgumentException("Timestamp outside v1 bounds");
        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
        this.targetDate = validDate(targetDate);
        if (type == null) throw new IllegalArgumentException("Command type required");
        this.type = type;
        if (type == Type.GRANT_MINUTES) {
            if (minutes == null || (minutes != 15 && minutes != 30 && minutes != 60) || enabled != null)
                throw new IllegalArgumentException("Invalid grant payload");
        } else if (type == Type.SET_MANUAL_LOCK) {
            if (enabled == null || minutes != null) throw new IllegalArgumentException("Invalid lock payload");
        } else if (minutes != null || enabled != null) {
            throw new IllegalArgumentException("Expected empty payload");
        }
        this.minutes = minutes;
        this.enabled = enabled;
    }

    static String canonicalUuid(String value) {
        if (value == null || !value.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
                || !UUID.fromString(value).toString().equals(value))
            throw new IllegalArgumentException("Invalid UUID");
        return value;
    }

    static String validDate(String value) {
        if (value == null || !value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") || value.startsWith("0000-"))
            throw new IllegalArgumentException("Invalid date format");
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        format.setLenient(false);
        ParsePosition pos = new ParsePosition(0);
        if (format.parse(value, pos) == null || pos.getIndex() != value.length())
            throw new IllegalArgumentException("Invalid date value");
        return value;
    }

    /** Fingerprint the typed fields; all values have fixed alphabets, so delimiters are unambiguous.
     * Both transports must decode using the SAME typed constructor. Never accept a supplied hash.
     */
    public String fingerprint() {
        String canonical = "1|" + deviceId + "|" + commandId + "|" + issuedAt + "|" + expiresAt
            + "|" + targetDate + "|" + type.name() + "|" + (minutes == null ? "" : minutes)
            + "|" + (enabled == null ? "" : enabled);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(64);
            for (byte b : digest) out.append(Character.forDigit((b >> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError("SHA-256 required", e);
        }
    }
}
