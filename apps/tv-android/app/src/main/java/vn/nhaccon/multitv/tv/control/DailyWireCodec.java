package vn.nhaccon.multitv.tv.control;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** V1 SDK-neutral shape decoder. Both transports MUST use the same typed DailyCommand.
 * No network, storage, clock, or authorization is performed here.
 */
public final class DailyWireCodec {
    private DailyWireCodec() {}

    public static DailyCommand decode(Map<?, ?> wire) {
        exact(wire, "schema_version", "command_id", "device_id", "issued_at", "expires_at",
                "type", "payload", "target_local_date");
        if (integer(wire.get("schema_version")) != 1)
            throw new IllegalArgumentException("Unsupported command schema version");
        String typeName = string(wire.get("type"));
        DailyCommand.Type type = DailyCommand.Type.valueOf(typeName);
        Object rawPayload = wire.get("payload");
        if (!(rawPayload instanceof Map)) throw new IllegalArgumentException("Payload must be map");
        Map<?, ?> payload = (Map<?, ?>) rawPayload;
        Integer minutes = null;
        Boolean enabled = null;
        if (type == DailyCommand.Type.GRANT_MINUTES) {
            exact(payload, "minutes");
            long value = integer(payload.get("minutes"));
            if (value != 15 && value != 30 && value != 60)
                throw new IllegalArgumentException("Unsupported grant amount");
            minutes = (int) value;
        } else if (type == DailyCommand.Type.SET_MANUAL_LOCK) {
            exact(payload, "enabled");
            Object rawEnabled = payload.get("enabled");
            if (!(rawEnabled instanceof Boolean))
                throw new IllegalArgumentException("Enabled must be boolean");
            enabled = (Boolean) rawEnabled;
        } else {
            exact(payload);
        }
        return new DailyCommand(string(wire.get("device_id")), string(wire.get("command_id")),
                integer(wire.get("issued_at")), integer(wire.get("expires_at")),
                string(wire.get("target_local_date")), type, minutes, enabled);
    }

    /** Firestore command envelope shape. creatorUid is a claim, NOT a local actor ID.
     * The SDK bridge must check verified server provenance, current device/family binding
     * and membership from the server, timestamp type and local pairing/controller mapping.
     * Even a well-formed envelope must never be executed directly.
     */
    public static final class CloudEnvelope {
        public final String claimedCreatorUid;
        public final DailyCommand command;

        private CloudEnvelope(String creator, DailyCommand command) {
            this.claimedCreatorUid = creator;
            this.command = command;
        }
    }

    public static CloudEnvelope decodeCloud(String expectedDeviceId, String documentId,
                                           Map<?, ?> envelope) {
        exact(envelope, "actor_uid", "created_at", "command");
        String creator = string(envelope.get("actor_uid"));
        if (!creator.matches("[A-Za-z0-9_-]{1,128}") || envelope.get("created_at") == null
                || !(envelope.get("command") instanceof Map))
            throw new IllegalArgumentException("Malformed cloud envelope");
        DailyCommand command = decode((Map<?, ?>) envelope.get("command"));
        if (!command.deviceId.equals(DailyCommand.canonicalUuid(expectedDeviceId))
                || !command.commandId.equals(DailyCommand.canonicalUuid(documentId)))
            throw new IllegalArgumentException("Mismatched target or command document");
        return new CloudEnvelope(creator, command);
    }

    private static void exact(Map<?, ?> map, String... allowed) {
        Set<String> expected = new HashSet<>(Arrays.asList(allowed));
        if (map == null || !expected.equals(map.keySet()))
            throw new IllegalArgumentException("Unexpected or missing command fields");
    }

    private static String string(Object raw) {
        if (!(raw instanceof String)) throw new IllegalArgumentException("String required");
        return (String) raw;
    }

    private static long integer(Object raw) {
        // Firestore uses Long for integers; parsers may supply Integer. Do not
        // coerce doubles/strings or overflow on cast. Timestamp values are seconds.
        if (!(raw instanceof Long || raw instanceof Integer || raw instanceof Short || raw instanceof Byte))
            throw new IllegalArgumentException("Integer required");
        return ((Number) raw).longValue();
    }
}
