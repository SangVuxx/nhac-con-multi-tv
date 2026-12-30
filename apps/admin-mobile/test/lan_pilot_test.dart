import 'package:flutter_test/flutter_test.dart';
import 'package:nhac_con_admin_mobile/lan_pilot.dart';

void main() {
  final pin = List.filled(64, 'a').join();
  final token = List.filled(43, 'b').join();
  const uuid = '8a9bb13b-376e-45d6-a5f2-4d1a7ab118ff';
  String qr(String host, [String port = '12345']) => 'nc1|$host|$port|$pin|$token|$uuid';

  test('valid private IPv4 invitation', () {
    final invite = PilotInvite.parse(qr('192.168.0.10'));
    expect(invite.host, '192.168.0.10');
    expect(invite.port, 12345);
    expect(invite.deviceId, uuid);
  });
  test('reject public, loopback, noncanonical and malformed invitations', () {
    for (final host in ['8.8.8.8', 'localhost', '127.0.0.1', '::1', '172.32.1.2', '169.254.0.1']) {
      expect(() => PilotInvite.parse(qr(host)), throwsFormatException);
    }
    expect(() => PilotInvite.parse(qr('10.0.0.2', '0')), throwsFormatException);
    expect(() => PilotInvite.parse(qr('10.0.0.2').replaceFirst(pin, 'bad')), throwsFormatException);
  });
  test('command IDs are version 4 UUIDs', () {
    final ids = List.generate(100, (_) => pilotUuid());
    expect(ids.toSet().length, 100);
    for (final id in ids) {
      expect(id, matches(RegExp(r'^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$')));
    }
  });
}
