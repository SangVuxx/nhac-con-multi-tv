import 'dart:math';

final _uuid = RegExp(r'^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$');
final _uid = RegExp(r'^[A-Za-z0-9_-]{1,128}$');
const maxWireInt = 9007199254740991;

String canonicalUuid(String value) {
  if (!_uuid.hasMatch(value)) throw const FormatException('Invalid UUID');
  return value;
}

String firebaseUid(String value) {
  if (!_uid.hasMatch(value)) throw const FormatException('Invalid UID');
  return value;
}

String localDate(String value) {
  if (!RegExp(r'^\d{4}-\d{2}-\d{2}$').hasMatch(value)) {
    throw const FormatException('Invalid TV day');
  }
  final day = DateTime.tryParse(value);
  if (day == null ||
      day.year < 1 ||
      day.toIso8601String().substring(0, 10) != value) {
    throw const FormatException('Invalid TV day');
  }
  return value;
}

int wireInt(Object? value, int max) {
  if (value is! int || value < 0 || value > max) {
    throw const FormatException('Invalid numeric value');
  }
  return value;
}

String createUuid() {
  final random = Random.secure();
  final bytes = List<int>.generate(16, (_) => random.nextInt(256));
  bytes[6] = (bytes[6] & 15) | 64;
  bytes[8] = (bytes[8] & 63) | 128;
  final h = bytes.map((b) => b.toRadixString(16).padLeft(2, '0')).join();
  return '${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20)}';
}

class TvSnapshot {
  const TvSnapshot._(this.day, this.used, this.remaining, this.revision,
      this.manualLock, this.updatedAt);
  final String day;
  final int used;
  final int? remaining; // null means unlimited, not zero.
  final int revision;
  final bool manualLock;
  final DateTime updatedAt;

  factory TvSnapshot.decode(Map<String, dynamic> data, DateTime updatedAt) {
    final expected = {'updated_at', 'local_date', 'used_seconds',
      'remaining_seconds', 'policy_revision', 'manual_lock'};
    if (data.keys.toSet().length != expected.length ||
        !data.keys.toSet().containsAll(expected) ||
        data['local_date'] is! String || data['manual_lock'] is! bool) {
      throw const FormatException('Invalid TV snapshot');
    }
    return TvSnapshot._(
        localDate(data['local_date'] as String),
        wireInt(data['used_seconds'], 172800),
        data['remaining_seconds'] == null ? null : wireInt(data['remaining_seconds'], maxWireInt),
        wireInt(data['policy_revision'], maxWireInt),
        data['manual_lock'] as bool, updatedAt.toUtc());
  }

  bool isFresh(DateTime now) {
    final age = now.toUtc().difference(updatedAt);
    return age >= const Duration(seconds: -30) && age <= const Duration(minutes: 5);
  }
}

class TvDevice {
  TvDevice({required String uid, required String deviceId, required this.name,
      required this.active, required this.snapshot})
      : uid = firebaseUid(uid), deviceId = canonicalUuid(deviceId) {
    if (name.trim().isEmpty || name.length > 80) {
      throw const FormatException('Invalid TV name');
    }
  }
  final String uid;
  final String deviceId;
  final String name;
  final bool active;
  final TvSnapshot? snapshot;
}

enum DailyAction { grantMinutes, freeToday, setManualLock, resetToday, endBreak }

class DailyCommand {
  DailyCommand._(this.id, this.deviceId, this.targetDay, this.issuedAt,
      this.action, this.payload);
  final String id;
  final String deviceId;
  final String targetDay;
  final int issuedAt;
  final DailyAction action;
  final Map<String, Object> payload;
  int get expiresAt => issuedAt + 90;
  String get type => switch (action) {
      DailyAction.grantMinutes => 'GRANT_MINUTES',
      DailyAction.freeToday => 'FREE_TODAY',
      DailyAction.setManualLock => 'SET_MANUAL_LOCK',
      DailyAction.resetToday => 'RESET_TODAY',
      DailyAction.endBreak => 'END_BREAK',
    };

  factory DailyCommand.create(TvDevice tv, DailyAction action, DateTime now,
      {int? minutes, bool? enabled, String? commandId}) {
    final s = tv.snapshot;
    if (!tv.active || s == null || !s.isFresh(now)) {
      throw const FormatException('TV status is not fresh');
    }
    final payload = <String, Object>{};
    if (action == DailyAction.grantMinutes) {
      if (!(const [15, 30, 60].contains(minutes)) || enabled != null) {
        throw const FormatException('Invalid grant');
      }
      payload['minutes'] = minutes!;
    } else if (action == DailyAction.setManualLock) {
      if (enabled == null || minutes != null) {
        throw const FormatException('Invalid lock');
      }
      payload['enabled'] = enabled;
    } else if (enabled != null || minutes != null) {
      throw const FormatException('Unexpected payload');
    }
    final second = now.millisecondsSinceEpoch ~/ 1000;
    if (second < 0 || second + 90 > 253402300799) {
      throw const FormatException('Invalid clock');
    }
    return DailyCommand._(canonicalUuid(commandId ?? createUuid()), tv.deviceId,
        s.day, second, action, Map.unmodifiable(payload));
  }

  Map<String, Object> toWire() => {
    'schema_version': 1, 'command_id': id, 'device_id': deviceId,
    'issued_at': issuedAt, 'expires_at': expiresAt, 'type': type,
    'payload': payload, 'target_local_date': targetDay,
  };
}

enum Delivery { waiting, unknown, applied, rejected, expired }

/// A server-confirmed receipt is the only thing that can resolve to applied.
Delivery decodeReceipt(DailyCommand command, Map<String, dynamic> envelope) {
  if (envelope.length != 2 || !envelope.containsKey('received_at') ||
      envelope['received_at'] == null || envelope['receipt'] is! Map) {
    throw const FormatException('Invalid receipt envelope');
  }
  final r = Map<String, dynamic>.from(envelope['receipt'] as Map);
  const keys = {'schema_version','command_id','device_id','status','policy_revision','finished_at','reason'};
  if (r.keys.toSet().length != keys.length || !r.keys.toSet().containsAll(keys) ||
      r['schema_version'] is! int || r['schema_version'] != 1 ||
      r['command_id'] != command.id || r['device_id'] != command.deviceId) {
    throw const FormatException('Receipt target mismatch');
  }
  wireInt(r['policy_revision'], maxWireInt);
  final finished = wireInt(r['finished_at'], 253402300799);
  if (r['status'] == 'applied' && r['reason'] == 'ok' &&
      finished >= command.issuedAt - 30 && finished < command.expiresAt) {
    return Delivery.applied;
  }
  if (r['status'] == 'expired' && r['reason'] == 'expired' &&
      finished >= command.expiresAt) return Delivery.expired;
  if (r['status'] == 'rejected' &&
      const ['future_timestamp', 'invalid_ttl', 'wrong_day', 'id_reused'].contains(r['reason'])) {
    return Delivery.rejected;
  }
  throw const FormatException('Invalid receipt status');
}
