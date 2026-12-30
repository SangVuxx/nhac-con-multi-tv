import 'package:flutter/material.dart';
import 'package:mobile_scanner/mobile_scanner.dart';
import 'lan_pilot.dart';

void main() => runApp(const PilotApp());

class PilotApp extends StatelessWidget {
  const PilotApp({super.key});
  @override
  Widget build(BuildContext context) => MaterialApp(
      title: 'Nhắc Con Admin',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(colorSchemeSeed: const Color(0xff147968), useMaterial3: true),
      home: const PilotHome());
}

class PilotHome extends StatefulWidget {
  const PilotHome({super.key});
  @override
  State<PilotHome> createState() => _PilotHomeState();
}

class _PilotHomeState extends State<PilotHome> {
  final tvs = <PilotTv>[];
  bool busy = false;
  String message = 'Kết nối cùng Wi-Fi với TV để bắt đầu.';
  Future<void> run(Future<String> Function() work) async {
    if (busy) return;
    setState(() { busy = true; message = 'Đang kết nối TV…'; });
    try {
      final result = await work();
      if (mounted) setState(() => message = result);
    } catch (_) {
      if (mounted) setState(() => message =
          'Không nhận được xác nhận. Kiểm tra cùng Wi-Fi, ngày giờ và phiên trên TV. Làm mới trạng thái trước khi thử lệnh lại.');
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  Future<void> addTv() async {
    final raw = await Navigator.of(context).push<String>(
        MaterialPageRoute(builder: (_) => const PairScanner()));
    if (!mounted || raw == null) return;
    await run(() async {
      final invite = PilotInvite.parse(raw);
      final tv = await invite.pair();
      if (mounted) setState(() {
        tvs.removeWhere((old) => old.endpoint.deviceId == tv.endpoint.deviceId);
        tvs.add(tv);
      });
      return 'Đã ghép nối ${tv.name}.';
    });
  }

  Future<void> confirm(PilotTv tv, String title, String type,
      [Map<String, dynamic> payload = const {}]) async {
    final yes = await showDialog<bool>(context: context, builder: (context) =>
      AlertDialog(title: Text(title), content: Text('Áp dụng cho ${tv.name} hôm nay?'),
        actions: [
          TextButton(onPressed: () => Navigator.pop(context, false), child: const Text('Hủy')),
          FilledButton(onPressed: () => Navigator.pop(context, true), child: const Text('Xác nhận')),
        ]));
    if (mounted && yes == true) await run(() => tv.command(type, payload));
  }

  Future<void> rename(PilotTv tv) async {
    final controller = TextEditingController(text: tv.name);
    final name = await showDialog<String>(context: context, builder: (context) =>
      AlertDialog(title: const Text('Tên TV'), content: TextField(controller: controller, maxLength: 40),
        actions: [
          TextButton(onPressed: () => Navigator.pop(context), child: const Text('Hủy')),
          FilledButton(onPressed: () => Navigator.pop(context, controller.text.trim()), child: const Text('Lưu')),
        ]));
    // Route transition may still use the controller until the dialog is gone.
    if (mounted && name != null && name.isNotEmpty) setState(() => tv.name = name);
  }

  String minutes(dynamic ms) {
    if (ms is! num) return 'Không giới hạn';
    return '${(ms / 60000).ceil()} phút';
  }

  Widget tvCard(PilotTv tv) {
    final state = tv.state;
    final locked = state['manual_lock'] == true;
    final status = const {
      'MANUAL_LOCK': 'Tạm khóa', 'BLOCKED_WINDOW': 'Ngoài khung giờ',
      'DAILY_LIMIT': 'Hết hạn mức', 'SESSION_BREAK': 'Đang nghỉ mắt', 'NONE': 'Bình thường'
    }[state['reason']] ?? 'Chưa rõ';
    return Card(
      margin: const EdgeInsets.only(bottom: 16),
      child: Padding(padding: const EdgeInsets.all(16), child: Column(
        crossAxisAlignment: CrossAxisAlignment.start, children: [
        Row(children: [
          const Icon(Icons.tv), const SizedBox(width: 10),
          Expanded(child: Text(tv.name, style: Theme.of(context).textTheme.titleLarge)),
          IconButton(tooltip: 'Đổi tên', onPressed: busy ? null : () => rename(tv), icon: const Icon(Icons.edit_outlined)),
          IconButton(tooltip: 'Bỏ TV khỏi điện thoại', onPressed: busy ? null : () => setState(() => tvs.remove(tv)), icon: const Icon(Icons.close)),
        ]),
        Text('${tv.endpoint.host} · ${state['date']} · $status'),
        const Divider(height: 24),
        Text('Đã xem: ${minutes(state['used_ms'])}'),
        Text('Hạn mức: ${state['limit']} phút · Thêm: ${state['bonus']} phút'),
        const SizedBox(height: 6),
        Text('Còn lại: ${minutes(state['remaining_ms'])}', style: Theme.of(context).textTheme.titleMedium),
        const SizedBox(height: 16),
        Wrap(spacing: 8, runSpacing: 8, children: [
          FilledButton.tonalIcon(onPressed: busy ? null : () => run(() async { await tv.refresh(); return 'Đã làm mới ${tv.name}.'; }),
            icon: const Icon(Icons.refresh), label: const Text('Làm mới')),
          for (final amount in [15, 30, 60])
            OutlinedButton(onPressed: busy ? null : () => confirm(tv, 'Thêm $amount phút', 'GRANT_MINUTES', {'minutes': amount}),
                child: Text('+$amount phút')),
          FilledButton(onPressed: busy ? null : () => confirm(tv,
              locked ? 'Bỏ tạm khóa' : 'Tạm khóa hôm nay', 'SET_MANUAL_LOCK', {'enabled': !locked}),
              child: Text(locked ? 'Bỏ tạm khóa' : 'Tạm khóa')),
          OutlinedButton(onPressed: busy ? null : () => confirm(tv, 'Không giới hạn hôm nay', 'FREE_TODAY'), child: const Text('Miễn hạn mức')),
          OutlinedButton(onPressed: busy ? null : () => confirm(tv, 'Kết thúc nghỉ mắt', 'END_BREAK'), child: const Text('Kết thúc nghỉ')),
          OutlinedButton(onPressed: busy ? null : () => confirm(tv, 'Xóa số phút đã xem', 'RESET_TODAY'), child: const Text('Đặt lại hôm nay')),
        ])
      ])),
    );
  }

  @override
  Widget build(BuildContext context) => Scaffold(
      appBar: AppBar(title: const Text('Nhắc Con Admin')),
      floatingActionButton: FloatingActionButton.extended(onPressed: busy ? null : addTv,
          icon: const Icon(Icons.qr_code_scanner), label: const Text('Thêm TV')),
      body: SafeArea(child: ListView(padding: const EdgeInsets.fromLTRB(16, 8, 16, 96), children: [
        Text('Quản lý TV qua Wi-Fi', style: Theme.of(context).textTheme.headlineSmall),
        const SizedBox(height: 8),
        Text('Bản thử nghiệm · Cloud chưa bật. Phiên tối đa 60 phút, không lưu khi đóng hẳn ứng dụng.',
            style: Theme.of(context).textTheme.bodyMedium),
        const SizedBox(height: 16),
        if (busy) const LinearProgressIndicator(),
        Text(message, style: TextStyle(color: Theme.of(context).colorScheme.primary)),
        const SizedBox(height: 16),
        if (tvs.isEmpty) const Card(child: Padding(padding: EdgeInsets.all(24), child: Column(children: [
          Icon(Icons.tv, size: 42), SizedBox(height: 12),
          Text('Chưa có TV', style: TextStyle(fontSize: 20, fontWeight: FontWeight.w600)),
          SizedBox(height: 8),
          Text('Trên TV: Cài đặt → Hệ thống → Admin Mobile · Wi-Fi → Bật phiên thử. Sau đó dùng nút Thêm TV để quét mã QR.', textAlign: TextAlign.center),
        ]))),
        for (final tv in tvs) tvCard(tv),
      ])));
}

class PairScanner extends StatefulWidget {
  const PairScanner({super.key});
  @override
  State<PairScanner> createState() => _PairScannerState();
}

class _PairScannerState extends State<PairScanner> {
  bool done = false;
  @override
  Widget build(BuildContext context) => Scaffold(
      appBar: AppBar(title: const Text('Quét QR ghép nối')),
      body: Column(children: [
        const Padding(padding: EdgeInsets.all(16), child: Text('Đưa camera vào mã QR đang hiển thị trên TV. Không quét mã từ người khác.')),
        Expanded(child: MobileScanner(onDetect: (capture) {
          if (done) return;
          for (final barcode in capture.barcodes) {
            final raw = barcode.rawValue;
            if (raw == null) continue;
            try { PilotInvite.parse(raw); } catch (_) { continue; }
            done = true;
            Navigator.of(context).pop(raw);
            break;
          }
        })),
      ]));
}
