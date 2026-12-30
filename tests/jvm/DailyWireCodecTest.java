import java.util.LinkedHashMap;
import java.util.Map;
import vn.nhaccon.multitv.tv.control.DailyCommand;
import vn.nhaccon.multitv.tv.control.DailyWireCodec;

public class DailyWireCodecTest {
    static final String TV = "10000000-0000-4000-8000-000000000001";
    static final String CMD = "20000000-0000-4000-8000-000000000001";
    static final String OTHER = "10000000-0000-4000-8000-000000000002";
    static int passed = 0;

    static Map<String, Object> map(Object... fields) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < fields.length; i += 2) result.put((String)fields[i], fields[i + 1]);
        return result;
    }
    static Map<String, Object> wire() {
        return map("schema_version", 1L, "command_id", CMD, "device_id", TV,
            "issued_at", 1720000000L, "expires_at", 1720000120L, "target_local_date", "2026-12-30",
            "type", "GRANT_MINUTES", "payload", map("minutes", 15L));
    }
    static Map<String, Object> envelope(Map<String, Object> wire) {
        // SDK-neutral placeholder, NOT a trusted timestamp; actual adapter must check type.
        return map("actor_uid", "owner-one", "created_at", new Object(), "command", wire);
    }
    static void check(boolean ok) {
        if (!ok) throw new AssertionError("Assertion failed");
    }
    static void reject(Runnable op) {
        try { op.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Malformed data was accepted");
    }
    static void test(String label, Runnable work) {
        work.run(); passed++; System.out.println("PASS " + label);
    }

    public static void main(String[] args) {
        test("same typed fingerprint for LAN and Firestore integers", () -> {
            Map<String, Object> lan = wire(); lan.put("schema_version", 1);
            lan.put("payload", map("minutes", 15));
            DailyCommand a = DailyWireCodec.decode(lan);
            DailyWireCodec.CloudEnvelope b = DailyWireCodec.decodeCloud(TV, CMD, envelope(wire()));
            check(a.fingerprint().equals(b.command.fingerprint()));
            check(b.claimedCreatorUid.equals("owner-one"));
        });
        test("all five daily types decode", () -> {
            for (String t : new String[]{"FREE_TODAY", "RESET_TODAY", "END_BREAK", "SET_MANUAL_LOCK"}) {
                Map<String, Object> w = wire(); w.put("type", t);
                w.put("payload", t.equals("SET_MANUAL_LOCK") ? map("enabled", false) : map());
                check(DailyWireCodec.decode(w).type.name().equals(t));
            }
        });
        test("reject missing and extra envelope/command fields", () -> {
            Map<String, Object> w = wire(); w.put("actor_id", "forged");
            reject(() -> DailyWireCodec.decode(w));
            Map<String, Object> missing = wire(); missing.remove("target_local_date");
            reject(() -> DailyWireCodec.decode(missing));
            Map<String, Object> e = envelope(wire()); e.put("admin", true);
            reject(() -> DailyWireCodec.decodeCloud(TV, CMD, e));
        });
        test("reject malformed version and unknown types", () -> {
            Map<String, Object> w = wire(); w.put("schema_version", 1.0);
            reject(() -> DailyWireCodec.decode(w));
            w.put("schema_version", 2L); reject(() -> DailyWireCodec.decode(w));
            w.put("schema_version", 1L); w.put("type", "SHELL");
            reject(() -> DailyWireCodec.decode(w));
        });
        test("reject grant overflow, fractional or coercible input", () -> {
            Map<String, Object> w = wire();
            for (Object n : new Object[]{15.0, 15.3, "15", Long.MAX_VALUE, 0L, 120L}) {
                w.put("payload", map("minutes", n)); reject(() -> DailyWireCodec.decode(w));
            }
            w.put("payload", map("minutes", 15, "admin", true));
            reject(() -> DailyWireCodec.decode(w));
        });
        test("reject lock string and wrong payload", () -> {
            Map<String, Object> w = wire(); w.put("type", "SET_MANUAL_LOCK"); w.put("payload", map("enabled", "true"));
            reject(() -> DailyWireCodec.decode(w));
            w.put("type", "RESET_TODAY"); w.put("payload", map("minutes", 15));
            reject(() -> DailyWireCodec.decode(w));
        });
        test("reject wrong document id or TV UUID", () -> {
            reject(() -> DailyWireCodec.decodeCloud(OTHER, CMD, envelope(wire())));
            reject(() -> DailyWireCodec.decodeCloud(TV, OTHER, envelope(wire())));
        });
        test("reject invalid dates, timestamps and UUIDs", () -> {
            Map<String, Object> w = wire(); w.put("target_local_date", "2026-02-30");
            reject(() -> DailyWireCodec.decode(w));
            w.put("target_local_date", "2026-12-30"); w.put("issued_at", Long.MAX_VALUE);
            reject(() -> DailyWireCodec.decode(w));
            w.put("issued_at", 1720000000L); w.put("command_id", "BAD");
            reject(() -> DailyWireCodec.decode(w));
        });
        test("reject malformed creator/missing timestamp/untyped command", () -> {
            Map<String, Object> e = envelope(wire());
            e.put("actor_uid", "a/b"); reject(() -> DailyWireCodec.decodeCloud(TV, CMD, e));
            e.put("actor_uid", "owner"); e.put("created_at", null);
            reject(() -> DailyWireCodec.decodeCloud(TV, CMD, e));
            e.put("created_at", new Object()); e.put("command", "not map");
            reject(() -> DailyWireCodec.decodeCloud(TV, CMD, e));
        });
        System.out.println(passed + " JVM wire-codec tests passed");
    }
}
