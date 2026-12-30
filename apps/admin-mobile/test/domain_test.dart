import 'package:flutter_test/flutter_test.dart';
import 'package:nhac_con_admin_mobile/domain.dart';

const deviceA = 'f13696c1-8173-491f-bfbd-e17bc2185249';
const deviceB = 'f13696c1-8173-491f-bfbd-e17bc218524a';
final now = DateTime.utc(2026, 12, 30, 6);
Map<String, dynamic> snapshot({int? remaining = 1200, String day = '2026-12-30'}) => {
  'updated_at': now, 'local_date': day, 'used_seconds': 3600,
  'remaining_seconds': remaining, 'policy_revision': 3, 'manual_lock': false,
};
TvDevice tv(String id, {DateTime? updated, bool active = true, int? remaining = 1200}) =>
    TvDevice(uid: 'tv-' + id.substring(id.length - 1), deviceId: id,
      name: 'Demo TV', active: active,
      snapshot: TvSnapshot.decode(snapshot(remaining: remaining), updated ?? now));

void main() {
  test('independent TV targets and fixed TV day, 90s TTL', () {
    final a = DailyCommand.create(tv(deviceA), DailyAction.grantMinutes, now, minutes: 30);
    final b = DailyCommand.create(tv(deviceB), DailyAction.grantMinutes, now, minutes: 30);
    expect(a.id, isNot(b.id));
    expect(a.toWire()['device_id'], deviceA);
    expect(b.toWire()['device_id'], deviceB);
    expect(a.targetDay, '2026-12-30');
    expect(a.expiresAt - a.issuedAt, 90);
    expect(a.toWire()['payload'], {'minutes': 30});
  });
  test('null remaining is unlimited, zero is exhausted', () {
    expect(tv(deviceA, remaining: null).snapshot!.remaining, isNull);
    expect(tv(deviceA, remaining: 0).snapshot!.remaining, 0);
  });
  test('reject stale, future, revoked and malformed target day', () {
    for (final t in [
      tv(deviceA, updated: now.subtract(const Duration(minutes: 6))),
      tv(deviceA, updated: now.add(const Duration(seconds: 31))),
      tv(deviceA, active: false),
    ]) {
      expect(() => DailyCommand.create(t, DailyAction.freeToday, now), throwsFormatException);
    }
    expect(() => TvSnapshot.decode(snapshot(day: '2026-02-31'), now), throwsFormatException);
    expect(() => TvSnapshot.decode(snapshot()..['used_seconds'] = 3.5, now), throwsFormatException);
  });
  test('only the five typed commands and legal payloads', () {
    final t = tv(deviceA);
    expect(DailyCommand.create(t, DailyAction.setManualLock, now, enabled: true).toWire()['payload'], {'enabled': true});
    for (final a in [DailyAction.freeToday, DailyAction.endBreak, DailyAction.resetToday]) {
      expect(DailyCommand.create(t, a, now).toWire()['payload'], isEmpty);
    }
    expect(() => DailyCommand.create(t, DailyAction.grantMinutes, now, minutes: 20), throwsFormatException);
    expect(() => DailyCommand.create(t, DailyAction.resetToday, now, minutes: 15), throwsFormatException);
    expect(() => DailyCommand.create(t, DailyAction.setManualLock, now), throwsFormatException);
  });
  test('an applied receipt must match target, command and TTL', () {
    final c = DailyCommand.create(tv(deviceA), DailyAction.grantMinutes, now, minutes: 30);
    Map<String, dynamic> receipt({String id = deviceA, String status = 'applied',
        String reason = 'ok', int? time}) => {
      'received_at': now, 'receipt': {
        'schema_version': 1, 'command_id': c.id, 'device_id': id,
        'status': status, 'reason': reason, 'policy_revision': 3,
        'finished_at': time ?? c.issuedAt + 1,
      }
    };
    expect(decodeReceipt(c, receipt()), Delivery.applied);
    expect(() => decodeReceipt(c, receipt(id: deviceB)), throwsFormatException);
    expect(() => decodeReceipt(c, receipt(time: c.expiresAt)), throwsFormatException);
    expect(decodeReceipt(c, receipt(status: 'expired', reason: 'expired', time: c.expiresAt)), Delivery.expired);
    expect(decodeReceipt(c, receipt(status: 'rejected', reason: 'wrong_day')), Delivery.rejected);
  });
}
