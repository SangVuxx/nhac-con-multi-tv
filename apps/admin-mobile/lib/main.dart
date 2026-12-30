import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:firebase_core/firebase_core.dart';
import 'package:firebase_auth/firebase_auth.dart';
import 'package:cloud_firestore/cloud_firestore.dart';
import 'domain.dart';
import 'firebase_admin.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  // No real Firebase project options. Explicit debug-only emulator opt-in.
  const enabled = bool.fromEnvironment('FIREBASE_EMULATOR');
  if (!enabled || !kDebugMode) {
    runApp(const MaterialApp(home: Scaffold(body: Center(child:
      Text('Nhắc Con Admin — chỉ dành cho kiểm thử Firebase Emulator.')))));
    return;
  }
  try {
    final app = await Firebase.initializeApp(name: 'nhac-con-admin-demo',
        options: const FirebaseOptions(apiKey: 'demo-test-only',
            appId: '1:1234567890:android:deadbeef',
            messagingSenderId: '1234567890', projectId: 'demo-nhac-con-multi-tv'));
    final host = !kIsWeb && defaultTargetPlatform == TargetPlatform.android
        ? '10.0.2.2' : '127.0.0.1';
    final auth = FirebaseAuth.instanceFor(app: app);
    await auth.useAuthEmulator(host, 9099, automaticHostMapping: false);
    final db = FirebaseFirestore.instanceFor(app: app);
    db.settings = const Settings(persistenceEnabled: false);
    db.useFirestoreEmulator(host, 8080, automaticHostMapping: false);
    runApp(AdminApp(backend: FirebaseAdmin(auth, db)));
  } catch (_) {
    runApp(const MaterialApp(home: Scaffold(body: Center(child:
      Text('Không khởi tạo được môi trường thử nghiệm. Không kết nối production.')))));
  }
}

class AdminApp extends StatelessWidget {
  const AdminApp({super.key, required this.backend});
  final FirebaseAdmin backend;

  @override
  Widget build(BuildContext context) => MaterialApp(
    debugShowCheckedModeBanner: false,
    title: 'Nhắc Con Admin',
    theme: ThemeData(useMaterial3: true, colorSchemeSeed: const Color(0xff126b64)),
    home: StreamBuilder<User?>(
      stream: backend.auth.userChanges(),
      builder: (context, snap) {
        final user = snap.data;
        if (snap.connectionState == ConnectionState.waiting && user == null) {
          return const Scaffold(body: Center(child: CircularProgressIndicator()));
        }
        if (user == null) return LoginPage(auth: backend.auth);
        if (!user.emailVerified) return VerifyPage(auth: backend.auth);
        return Dashboard(key: ValueKey(user.uid), backend: backend, uid: user.uid);
      },
    ),
  );
}

class LoginPage extends StatefulWidget {
  const LoginPage({super.key, required this.auth});
  final FirebaseAuth auth;
  @override
  State<LoginPage> createState() => _LoginPageState();
}
class _LoginPageState extends State<LoginPage> {
  final email = TextEditingController();
  final password = TextEditingController();
  bool busy = false;
  String? error;
  @override
  void dispose() { email.dispose(); password.dispose(); super.dispose(); }
  Future<void> submit(bool register) async {
    setState(() { busy = true; error = null; });
    try {
      if (register) {
        await widget.auth.createUserWithEmailAndPassword(email: email.text.trim(), password: password.text);
      } else {
        await widget.auth.signInWithEmailAndPassword(email: email.text.trim(), password: password.text);
      }
    } catch (_) {
      if (mounted) setState(() => error = 'Không xác thực được. Kiểm tra tài khoản thử nghiệm và emulator.');
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }
  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(title: const Text('Nhắc Con Admin')),
    body: Center(child: ConstrainedBox(constraints: const BoxConstraints(maxWidth: 460),
      child: ListView(shrinkWrap: true, padding: const EdgeInsets.all(24), children: [
        const Icon(Icons.tv_rounded, size: 54),
        Text('Quản lý TV của gia đình', style: Theme.of(context).textTheme.headlineSmall, textAlign: TextAlign.center),
        const SizedBox(height: 8),
        const Text('Môi trường thử nghiệm — không dùng tài khoản thật.', textAlign: TextAlign.center),
        const SizedBox(height: 24),
        TextField(controller: email, decoration: const InputDecoration(labelText: 'Email thử nghiệm'), keyboardType: TextInputType.emailAddress),
        TextField(controller: password, decoration: const InputDecoration(labelText: 'Mật khẩu'), obscureText: true),
        const SizedBox(height: 20),
        FilledButton(onPressed: busy ? null : () => submit(false), child: const Text('Đăng nhập')),
        OutlinedButton(onPressed: busy ? null : () => submit(true), child: const Text('Tạo tài khoản thử nghiệm')),
        if (error != null) Text(error!, style: TextStyle(color: Theme.of(context).colorScheme.error)),
      ]),
    )),
  );
}

class VerifyPage extends StatefulWidget {
  const VerifyPage({super.key, required this.auth});
  final FirebaseAuth auth;
  @override
  State<VerifyPage> createState() => _VerifyPageState();
}
class _VerifyPageState extends State<VerifyPage> {
  String message = 'Xác minh email trong Auth Emulator trước khi quản lý TV.';
  bool busy = false;
  Future<void> run(bool send) async {
    setState(() => busy = true);
    try {
      final user = widget.auth.currentUser!;
      if (send) {
        await user.sendEmailVerification();
        if (mounted) setState(() => message = 'Đã tạo mã xác minh trong Auth Emulator.');
      } else {
        await user.reload();
        await widget.auth.currentUser?.getIdToken(true);
        if (mounted) setState(() => message = 'Nếu chưa xác minh, kiểm tra OOB code trong emulator.');
      }
    } catch (_) {
      if (mounted) setState(() => message = 'Không kết nối được Auth Emulator.');
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }
  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(title: const Text('Xác minh email')),
    body: Padding(padding: const EdgeInsets.all(24), child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch, children: [
        Text(message),
        FilledButton(onPressed: busy ? null : () => run(true), child: const Text('Tạo mã xác minh')),
        OutlinedButton(onPressed: busy ? null : () => run(false), child: const Text('Kiểm tra trạng thái')),
        TextButton(onPressed: () => widget.auth.signOut(), child: const Text('Đăng xuất')),
      ],
    )),
  );
}

class PendingCommand {
  PendingCommand(this.command, this.delivery);
  final DailyCommand command;
  Delivery delivery;
}

class Dashboard extends StatefulWidget {
  const Dashboard({super.key, required this.backend, required this.uid});
  final FirebaseAdmin backend;
  final String uid;
  @override
  State<Dashboard> createState() => _DashboardState();
}
class _DashboardState extends State<Dashboard> {
  late String family = widget.uid;
  late Future<List<TvDevice>> items = widget.backend.devices(family).timeout(const Duration(seconds: 12));
  final pending = <String, PendingCommand>{};
  final working = <String>{};

  void refresh() => setState(() => items = widget.backend.devices(family).timeout(const Duration(seconds: 12)));
  void toast(String value) {
    if (mounted) ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(value)));
  }
  Future<void> createFamily() async {
    try {
      await widget.backend.createFamily('Gia đình thử nghiệm').timeout(const Duration(seconds: 12));
      if (mounted) refresh();
    } catch (_) { toast('Không tạo được gia đình. Kiểm tra emulator.'); }
  }

  Future<void> send(TvDevice tv, DailyAction action, {int? minutes, bool? lock}) async {
    if (working.contains(tv.uid) || pending.containsKey(tv.uid)) return;
    try {
      final command = DailyCommand.create(tv, action, DateTime.now(), minutes: minutes, enabled: lock);
      final confirmed = await showDialog<bool>(context: context, builder: (context) => AlertDialog(
        title: Text('Gửi lệnh đến ${tv.name}?'),
        content: Text('${command.type} • Ngày trên TV: ${command.targetDay}\nChỉ môi trường kiểm thử.'),
        actions: [
          TextButton(onPressed: () => Navigator.pop(context, false), child: const Text('Hủy')),
          FilledButton(onPressed: () => Navigator.pop(context, true), child: const Text('Gửi lệnh')),
        ],
      ));
      if (!mounted || confirmed != true || pending.containsKey(tv.uid)) return;
      setState(() { pending[tv.uid] = PendingCommand(command, Delivery.unknown); working.add(tv.uid); });
      try {
        await widget.backend.send(family, tv, command).timeout(const Duration(seconds: 10));
        if (mounted) setState(() => pending[tv.uid]!.delivery = Delivery.waiting);
      } catch (_) {
        toast('Chưa xác định kết quả gửi. Kiểm tra xác nhận, không gửi lại lệnh mới.');
      } finally {
        if (mounted) setState(() => working.remove(tv.uid));
      }
    } catch (_) { toast('Trạng thái TV đã cũ hoặc lệnh không hợp lệ. Tải lại.'); }
  }

  Future<void> checkReceipt(TvDevice tv) async {
    final p = pending[tv.uid];
    if (p == null || working.contains(tv.uid)) return;
    setState(() => working.add(tv.uid));
    try {
      final delivery = await widget.backend.receipt(family, tv, p.command).timeout(const Duration(seconds: 10));
      if (mounted) setState(() => p.delivery =
          delivery == Delivery.waiting && p.delivery == Delivery.unknown ? Delivery.unknown : delivery);
    } catch (_) { toast('Chưa đọc được xác nhận từ TV.'); }
    finally { if (mounted) setState(() => working.remove(tv.uid)); }
  }

  // Only a definitive receipt allows the next action, never an ambiguous timeout.
  bool definitive(Delivery d) => [Delivery.applied, Delivery.rejected, Delivery.expired].contains(d);
  String stateText(Delivery d) => switch (d) {
    Delivery.waiting => 'Đã gửi • Chờ TV xác nhận',
    Delivery.unknown => 'Chưa xác định • Không gửi trùng',
    Delivery.applied => 'TV đã thực hiện',
    Delivery.rejected => 'TV từ chối',
    Delivery.expired => 'Lệnh hết hạn',
  };

  Widget tvCard(TvDevice tv) {
    final s = tv.snapshot;
    final fresh = s != null && s.isFresh(DateTime.now());
    final p = pending[tv.uid];
    final canSend = tv.active && fresh && p == null && !working.contains(tv.uid);
    return Card(child: Padding(padding: const EdgeInsets.all(16),
      child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        ListTile(contentPadding: EdgeInsets.zero, leading: const Icon(Icons.tv),
          title: Text(tv.name, style: const TextStyle(fontWeight: FontWeight.bold)),
          subtitle: Text(!tv.active ? 'Đã thu hồi' : fresh ? 'Có dữ liệu mới (không khẳng định đang bật)' : 'Chưa có dữ liệu mới')),
        if (s != null) ...[
          Text('Ngày trên TV: ${s.day}'),
          Text('Đã xem: ${s.used ~/ 60} phút'),
          Text(s.remaining == null ? 'Không giới hạn hôm nay' : 'Còn: ${s.remaining! ~/ 60} phút',
            style: Theme.of(context).textTheme.headlineSmall),
          Text('Tạm khóa: ${s.manualLock ? "Bật" : "Tắt"}'),
          Text('Cập nhật: ${s.updatedAt.toLocal()}'),
        ],
        const SizedBox(height: 12),
        Wrap(spacing: 8, runSpacing: 8, children: [
          for (final n in [15, 30, 60])
            OutlinedButton(onPressed: canSend ? () => send(tv, DailyAction.grantMinutes, minutes: n) : null, child: Text('+$n phút')),
          OutlinedButton(onPressed: canSend ? () => send(tv, DailyAction.freeToday) : null, child: const Text('Tự do hôm nay')),
          OutlinedButton(onPressed: canSend ? () => send(tv, DailyAction.setManualLock, lock: s?.manualLock != true) : null,
            child: Text(s?.manualLock == true ? 'Bỏ tạm khóa' : 'Tạm khóa')),
          OutlinedButton(onPressed: canSend ? () => send(tv, DailyAction.resetToday) : null, child: const Text('Reset hôm nay')),
          OutlinedButton(onPressed: canSend ? () => send(tv, DailyAction.endBreak) : null, child: const Text('Kết thúc nghỉ mắt')),
        ]),
        if (p != null) ...[
          const Divider(),
          Text(stateText(p.delivery)),
          if (!definitive(p.delivery))
            TextButton(onPressed: working.contains(tv.uid) ? null : () => checkReceipt(tv), child: const Text('Kiểm tra xác nhận')),
          if (definitive(p.delivery))
            TextButton(onPressed: () { setState(() => pending.remove(tv.uid)); refresh(); }, child: const Text('Tải trạng thái mới')),
        ],
      ]),
    ));
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(title: const Text('TV gia đình'), actions: [
      IconButton(onPressed: refresh, icon: const Icon(Icons.refresh), tooltip: 'Tải lại'),
      IconButton(onPressed: pending.isEmpty ? () => widget.backend.auth.signOut() : null,
          icon: const Icon(Icons.logout), tooltip: 'Đăng xuất'),
    ]),
    body: Column(children: [
      Container(width: double.infinity, color: Theme.of(context).colorScheme.secondaryContainer,
        padding: const EdgeInsets.all(12), child: const Text('Firebase Emulator • Chưa phải bản quản lý TV thật.')),
      Expanded(child: FutureBuilder<List<TvDevice>>(future: items, builder: (context, snap) {
        if (snap.connectionState == ConnectionState.waiting) return const Center(child: CircularProgressIndicator());
        if (snap.hasError) return Center(child: Column(mainAxisSize: MainAxisSize.min, children: [
          const Text('Chưa đọc được danh sách TV.'),
          FilledButton(onPressed: createFamily, child: const Text('Tạo gia đình thử nghiệm')),
          TextButton(onPressed: refresh, child: const Text('Thử lại')),
        ]));
        final devices = snap.data ?? [];
        return ListView(padding: const EdgeInsets.all(16), children: [
          Text('${devices.length} TV • Hạn mức riêng từng TV', style: Theme.of(context).textTheme.titleLarge),
          if (devices.isEmpty) ...[
            const SizedBox(height: 16),
            const Text('Chưa có TV đã ghép nối. Luồng QR/LAN đang phát triển.'),
            OutlinedButton(onPressed: createFamily, child: const Text('Tạo gia đình thử nghiệm')),
          ],
          for (final tv in devices) tvCard(tv),
        ]);
      })),
    ]),
  );
}
