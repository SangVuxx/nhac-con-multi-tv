// Development-only, local Wi-Fi transport. Credentials exist only in memory.
import 'dart:convert';
import 'dart:io';
import 'dart:math';
import 'package:crypto/crypto.dart';
import 'usage_report.dart';
import 'phone_snapshot.dart';

class PilotInvite {
  final String host, pin, invitation, deviceId;
  final int port;
  final bool isPhone;
  const PilotInvite(this.host, this.port, this.pin, this.invitation, this.deviceId, {this.isPhone=false});

  static PilotInvite parse(String text) {
    final p = text.trim().split('|');
    if (p.length != 6 || (p[0] != 'nc1' && p[0] != 'ncphone1')) {
      throw const FormatException('Mã QR không thuộc Nhắc Con TV hoặc Phone.');
    }
    final ip = InternetAddress.tryParse(p[1]);
    final port = int.tryParse(p[2]);
    final bytes = ip?.rawAddress;
    final local = ip?.type == InternetAddressType.IPv4 && bytes != null &&
        (bytes[0] == 10 || (bytes[0] == 172 && bytes[1] >= 16 && bytes[1] <= 31) ||
            (bytes[0] == 192 && bytes[1] == 168));
    if (!local || port == null || port < 1 || port > 65535 ||
        !RegExp(r'^[a-f0-9]{64}$').hasMatch(p[3]) ||
        !RegExp(r'^[A-Za-z0-9_-]{43}$').hasMatch(p[4]) ||
        !RegExp(r'^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$').hasMatch(p[5])) {
      throw const FormatException('Mã QR không hợp lệ hoặc không phải địa chỉ LAN.');
    }
    return PilotInvite(p[1], port, p[3], p[4], p[5], isPhone:p[0]=='ncphone1');
  }

  Future<Map<String, dynamic>> request(Map<String, dynamic> request) async {
    // Never send a credential before the exact scanned certificate is verified,
    // even if the platform accepted the certificate without the callback.
    final socket = await SecureSocket.connect(host, port,
        timeout: const Duration(seconds: 5),
        onBadCertificate: (cert) => sha256.convert(cert.der).toString() == pin);
    try {
      final cert = socket.peerCertificate;
      if (cert == null || sha256.convert(cert.der).toString() != pin) {
        throw const FormatException('Chứng chỉ thiết bị không khớp QR.');
      }
      socket.add(utf8.encode('${jsonEncode(request)}\n'));
      await socket.flush().timeout(const Duration(seconds: 5));
      final bytes = <int>[];
      await for (final chunk in socket.timeout(const Duration(seconds: 8))) {
        for (final byte in chunk) {
          if (byte == 10) {
            final data = jsonDecode(utf8.decode(bytes));
            if (data is! Map<String, dynamic> ||
                data['ok'] != true || data['device_id'] != deviceId ||
                (isPhone ? data['device_kind'] != 'phone' : data['device_kind'] == 'phone')) {
              throw const FormatException('Thiết bị trả về dữ liệu không hợp lệ.');
            }
            return data;
          }
          if (bytes.length >= 8192) {
            throw const FormatException('Phản hồi quá lớn.');
          }
          bytes.add(byte);
        }
      }
      throw const FormatException('Thiết bị không trả lời. Phiên có thể đã hết hạn.');
    } finally {
      socket.destroy();
    }
  }

  Future<PilotTv> pair() async {
    final state = await request({'op': 'pair', 'token': invitation});
    final credential = state.remove('credential');
    if (credential is! String || !RegExp(r'^[A-Za-z0-9_-]{43}$').hasMatch(credential)) {
      throw const FormatException('Thiết bị chưa cấp phiên.');
    }
    // Do not retain the one-use invitation once paired.
    final tv = PilotTv(PilotInvite(host, port, pin, '', deviceId, isPhone:isPhone), credential, state);
    await tv.refreshReport();
    return tv;
  }
}

String pilotUuid() {
  final random = Random.secure();
  final bytes = List<int>.generate(16, (_) => random.nextInt(256));
  bytes[6] = (bytes[6] & 15) | 64;
  bytes[8] = (bytes[8] & 63) | 128;
  final hex = bytes.map((b) => b.toRadixString(16).padLeft(2, '0')).join();
  return '${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}';
}

class PilotTv {
  final PilotInvite endpoint;
  final String _credential;
  Map<String, dynamic> state;
  String name;
  UsageReport? report;
  PhoneSnapshot? phoneSnapshot;
  bool get isPhone => endpoint.isPhone;
  bool reportFailed = false;
  bool online = true;
  DateTime lastSeen = DateTime.now();
  DateTime? reportUpdatedAt;
  bool get supportsReport => !isPhone && state['usage_report_v'] == 1;
  PilotTv(this.endpoint, this._credential, this.state)
      : name = endpoint.isPhone ? 'Điện thoại ${endpoint.host}' : 'TV ${endpoint.host}' {
    if(isPhone) phoneSnapshot=PhoneSnapshot.decode(state);
  }

  Future<void> refreshReport() async {
    if (isPhone) return;
    if (!supportsReport) {
      report = null;
      reportFailed = false;
      return;
    }
    try {
      final data = await endpoint.request({'op': 'usage', 'token': _credential});
      report = UsageReport.decode(data);
      reportFailed = false;
      reportUpdatedAt = DateTime.now();
    } catch (_) {
      // An unavailable chart must not make a successful TV command appear failed.
      reportFailed = true;
    }
  }

  Future<void> refresh({bool includeReport = true}) async {
    try {
      final next = await endpoint.request({'op': 'status', 'token': _credential});
      if(isPhone) phoneSnapshot=PhoneSnapshot.decode(next);
      state=next;
      online = true;
      lastSeen = DateTime.now();
    } catch (_) {
      online = false;
      reportFailed = true;
      rethrow;
    }
    if (includeReport) await refreshReport();
  }

  Future<String> command(String type, [Map<String, dynamic> payload = const {}]) async {
    if(isPhone) throw const FormatException('Lệnh TV không áp dụng cho Phone.');
    // Always refresh to use the TV's local day. If an acknowledgement is
    // lost, do not auto-resend a new command; show uncertain outcome.
    await refresh(includeReport: false);
    final now = DateTime.now().millisecondsSinceEpoch ~/ 1000;
    final commandId = pilotUuid();
    final result = await endpoint.request({
      'op': 'command',
      'token': _credential,
      'command': {
        'schema_version': 1,
        'command_id': commandId,
        'device_id': endpoint.deviceId,
        'issued_at': now,
        'expires_at': now + 90,
        'type': type,
        'payload': payload,
        'target_local_date': state['date'],
      }
    });
    if (result['command_id'] != commandId) {
      throw const FormatException('Không xác nhận được lệnh.');
    }
    state = result;
    online = true;
    lastSeen = DateTime.now();
    await refreshReport();
    return result['outcome'] == 'APPLIED'
        ? 'TV đã xác nhận.'
        : 'TV từ chối: ${result['receipt_reason']}.';
  }
  Future<String> phoneCommand(PhoneGroup group, int minutes, bool grant, PhoneSnapshot expected) async {
    if(!isPhone) throw const FormatException('Lệnh Phone không áp dụng cho TV.');
    final id=pilotUuid();
    try {
      final reply=await endpoint.request({
        'op':'phone_command','token':_credential,
        'command':{
          'command_id':id,'type':grant?'GRANT_MINUTES':'SET_LIMIT',
          'group':group.wire,'minutes':minutes,
          'expected_revision':expected.revision,'date':expected.date,
        },
      });
      if(reply['command_id']!=id||!['APPLIED','CONFLICT','REJECTED'].contains(reply['outcome'])) {
        throw const FormatException('Không xác nhận được lệnh Phone.');
      }
      phoneSnapshot=PhoneSnapshot.decode(reply);
      state=reply;online=true;lastSeen=DateTime.now();
      if(reply['outcome']=='APPLIED') return 'Điện thoại đã xác nhận.';
      if(reply['outcome']=='CONFLICT') return 'Cài đặt hoặc ngày đã đổi; xem trạng thái mới trước khi thử lại.';
      return reply['receipt_reason']=='DAILY_CAP'?'Hạn mức vượt quá giới hạn ngày.':'Điện thoại từ chối; kiểm tra phiên.';
    } catch (_) {
      online=false;
      rethrow; // No automatic resend of an uncertain grant.
    }
  }

}
