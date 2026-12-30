import 'dart:async';
import 'package:flutter/material.dart';
import 'package:mobile_scanner/mobile_scanner.dart';
import 'lan_pilot.dart';
import 'usage_report.dart';
import 'usage_widgets.dart';
import 'phone_snapshot.dart';
import 'phone_widgets.dart';
import 'package:flutter/services.dart';

void main() => runApp(const PilotApp());

class PilotApp extends StatelessWidget {
  const PilotApp({super.key});
  @override
  Widget build(BuildContext context) {
    final scheme = ColorScheme.fromSeed(seedColor: const Color(0xff166b62),
        primary: const Color(0xff166b62), tertiary: const Color(0xff789eac));
    return MaterialApp(
      title: 'Nhắc Con Admin',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(colorScheme: scheme, useMaterial3: true,
        scaffoldBackgroundColor: const Color(0xfff3f6f5),
        cardTheme: const CardThemeData(color: Colors.white, elevation: 0, margin: EdgeInsets.zero,
          shape: RoundedRectangleBorder(borderRadius: BorderRadius.all(Radius.circular(20)))),
        appBarTheme: const AppBarTheme(backgroundColor: Color(0xfff3f6f5), surfaceTintColor: Colors.transparent,
          centerTitle: false)),
      home: const PilotHome());
  }
}

class PilotHome extends StatefulWidget {
  const PilotHome({super.key});
  @override
  State<PilotHome> createState() => _PilotHomeState();
}

class _PilotHomeState extends State<PilotHome> {
  final tvs = <PilotTv>[];
  String? selectedId;
  int page = 0;
  bool busy = false;
  bool modalOpen = false;
  String? message;
  Timer? timer;

  PilotTv? get selected {
    for (final tv in tvs) {
      if (tv.endpoint.deviceId == selectedId) return tv;
    }
    return tvs.isEmpty ? null : tvs.first;
  }

  @override
  void initState() {
    super.initState();
    timer = Timer.periodic(const Duration(seconds: 20), (_) {
      final tv = selected;
      if (mounted && !busy && !modalOpen && tv != null &&
          WidgetsBinding.instance.lifecycleState == AppLifecycleState.resumed) {
        unawaited(refresh(tv, silent: true));
      }
    });
  }

  @override
  void dispose() {
    timer?.cancel();
    super.dispose();
  }

  Future<void> run(Future<String> Function() work, {bool silent = false}) async {
    if (busy) return;
    setState(() { busy = true; if (!silent) message = null; });
    try {
      final result = await work();
      if (mounted && !silent) setState(() => message = result);
    } catch (_) {
      if (mounted) setState(() => message =
          'Không nhận được xác nhận từ thiết bị. Kiểm tra Wi-Fi và phiên ghép nối, rồi làm mới trạng thái trước khi thử lại.');
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  Future<void> refresh(PilotTv tv, {bool silent = false}) =>
      run(() async { await tv.refresh(); return 'Đã cập nhật ${tv.name}.'; }, silent: silent);

  Future<void> addTv() async {
    if (busy || modalOpen) return;
    modalOpen = true;
    String? raw;
    try {
      raw = await Navigator.of(context).push<String>(
          MaterialPageRoute(builder: (_) => const PairScanner()));
    } finally { modalOpen = false; }
    if (!mounted || raw == null) return;
    final qr = raw;
    await run(() async {
      final invite = PilotInvite.parse(qr);
      final tv = await invite.pair();
      if (mounted) setState(() {
        tvs.removeWhere((old) => old.endpoint.deviceId == tv.endpoint.deviceId);
        tvs.add(tv);
        selectedId = tv.endpoint.deviceId;
        page = 0;
      });
      return 'Đã ghép nối ${tv.name}.';
    });
  }

  Future<void> confirm(PilotTv tv, String title, String type,
      [Map<String, dynamic> payload = const {}]) async {
    final description = type == 'RESET_TODAY'
      ? 'Đặt lại thời gian tính vào hạn mức hôm nay của ${tv.name}. Lịch sử xem vẫn được giữ.'
      : 'Áp dụng cho ${tv.name} hôm nay?';
    if (busy || modalOpen) return;
    modalOpen = true;
    bool? yes;
    try {
      yes = await showDialog<bool>(context: context, builder: (context) =>
        AlertDialog(title: Text(title), content: Text(description), actions: [
          TextButton(onPressed: () => Navigator.pop(context, false), child: const Text('Hủy')),
          FilledButton(onPressed: () => Navigator.pop(context, true), child: const Text('Xác nhận')),
        ]));
    } finally { modalOpen = false; }
    if (mounted && yes == true) await run(() => tv.command(type, payload));
  }

  Future<void> editPhone(PilotTv tv,PhoneBudget budget,PhoneSnapshot expected) async {
    if(busy||modalOpen||!tv.online)return;
    modalOpen=true;
    String value=budget.base.toString();
    int? result;
    try{
      result=await showDialog<int>(context:context,builder:(context)=>StatefulBuilder(builder:(context,update){
        final n=int.tryParse(value);
        final valid=n!=null&&n>=0&&n<=1440;
        return AlertDialog(title:Text('Hạn mức ${budget.group.label}'),
          content:Column(mainAxisSize:MainAxisSize.min,children:[
            TextFormField(initialValue:value,keyboardType:TextInputType.number,
              inputFormatters:[FilteringTextInputFormatter.digitsOnly,LengthLimitingTextInputFormatter(4)],
              decoration:const InputDecoration(labelText:'Phút mỗi ngày (0–1440)'),
              onChanged:(text)=>update(()=>value=text)),
            const SizedBox(height:10),const Text('Áp dụng cho mọi ngày; giờ bổ sung hôm nay và hạn mức từng app vẫn giữ.'),
          ]),actions:[TextButton(onPressed:()=>Navigator.pop(context),child:const Text('Hủy')),
            FilledButton(onPressed:valid?()=>Navigator.pop(context,n):null,child:const Text('Xác nhận'))]);
      }));
    }finally{modalOpen=false;}
    if(mounted&&result!=null){final minutes=result;await run(()=>tv.phoneCommand(budget.group,minutes,false,expected));}
  }

  Future<void> grantPhone(PilotTv tv,PhoneBudget budget,int minutes,PhoneSnapshot expected) async {
    if(busy||modalOpen||!tv.online)return;
    modalOpen=true;
    bool? confirmed;
    try{
      confirmed=await showDialog<bool>(context:context,builder:(context)=>AlertDialog(
        title:Text('Thêm $minutes phút ${budget.group.label}'),
        content:Text('Chỉ áp dụng ngày ${expected.date} trên ${tv.name}. Hạn mức riêng từng app vẫn giữ.'),
        actions:[TextButton(onPressed:()=>Navigator.pop(context,false),child:const Text('Hủy')),
          FilledButton(onPressed:()=>Navigator.pop(context,true),child:const Text('Xác nhận'))]));
    }finally{modalOpen=false;}
    if(mounted&&confirmed==true)await run(()=>tv.phoneCommand(budget.group,minutes,true,expected));
  }

  Future<void> rename(PilotTv tv) async {
    if (busy || modalOpen) return;
    modalOpen = true;
    String value = tv.name;
    String? name;
    try {
      name = await showDialog<String>(context: context, builder: (context) =>
        AlertDialog(title: const Text('Tên thiết bị'), content: TextFormField(initialValue: tv.name,
            maxLength: 40, onChanged: (text) => value = text),
          actions: [
            TextButton(onPressed: () => Navigator.pop(context), child: const Text('Hủy')),
            FilledButton(onPressed: () => Navigator.pop(context, value.trim()), child: const Text('Lưu')),
          ]));
    } finally { modalOpen = false; }
    if (mounted && name != null && name.isNotEmpty) {
      final newName = name;
      setState(() => tv.name = newName);
    }
  }

  String status(PilotTv tv) => const {
    'MANUAL_LOCK': 'Tạm khóa', 'BLOCKED_WINDOW': 'Ngoài khung giờ',
    'DAILY_LIMIT': 'Hết hạn mức', 'SESSION_BREAK': 'Đang nghỉ mắt', 'NONE': 'Bình thường'
  }[tv.state['reason']] ?? 'Chưa rõ';

  String timeLabel(DateTime time) =>
      '${time.hour.toString().padLeft(2, '0')}:${time.minute.toString().padLeft(2, '0')}';

  Widget connection(PilotTv tv) {
    final recentlySeen = DateTime.now().difference(tv.lastSeen).inSeconds < 45;
    final active = tv.online && recentlySeen;
    final color = active ? const Color(0xff166b62) : const Color(0xff9b6a28);
    return Row(mainAxisSize: MainAxisSize.min, children: [
      Container(width: 8, height: 8, decoration: BoxDecoration(color: color, shape: BoxShape.circle)),
      const SizedBox(width: 6),
      Text(active ? 'Đã kết nối' : tv.online ? 'Chưa cập nhật' : 'Mất kết nối',
        style: TextStyle(color: color, fontSize: 12, fontWeight: FontWeight.w600)),
    ]);
  }

  Widget deviceSelector(PilotTv tv) {
    return Card(child: Padding(padding: const EdgeInsets.fromLTRB(14, 8, 12, 10), child: Column(
      crossAxisAlignment: CrossAxisAlignment.start, children: [
      DropdownButtonHideUnderline(child: DropdownButton<String>(
        isExpanded: true,
        value: tv.endpoint.deviceId,
        icon: const Icon(Icons.expand_more_rounded),
        items: tvs.map((item) => DropdownMenuItem(value: item.endpoint.deviceId,
          child: Row(children: [Icon(item.isPhone ? Icons.smartphone_rounded : Icons.tv_rounded, size: 20), const SizedBox(width: 10),
            Expanded(child: Text(item.name, overflow: TextOverflow.ellipsis,
                style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w600)))]))).toList(),
        onChanged: busy ? null : (value) {
          if (value != null) {
            setState(() { selectedId = value; message = null; });
            final current = selected;
            if (current != null) unawaited(refresh(current, silent: true));
          }
        },
      )),
      Row(children: [
        connection(tv),
        const Spacer(),
        Text('Cập nhật ${timeLabel(tv.lastSeen)}', style: Theme.of(context).textTheme.bodySmall),
      ]),
    ])));
  }

  int intValue(dynamic value) => value is int && value >= 0 ? value : 0;

  Widget budgetCard(PilotTv tv) {
    final state = tv.state;
    final remaining = state['remaining_ms'];
    final used = intValue(state['used_ms']);
    final allowance = intValue(state['limit']) + intValue(state['bonus']);
    final maxMs = allowance * 60000;
    final unlimited = remaining == null;
    final progress = maxMs > 0 ? (used / maxMs).clamp(0.0, 1.0).toDouble() : 0.0;
    return Container(
      padding: const EdgeInsets.all(22),
      decoration: BoxDecoration(color: const Color(0xff164e49), borderRadius: BorderRadius.circular(24)),
      child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        Row(children: [
          const Expanded(child: Text('Thời gian còn lại', style: TextStyle(color: Color(0xffd1ebe4), fontWeight: FontWeight.w500))),
          Flexible(child: Text(status(tv), textAlign: TextAlign.end,
              style: const TextStyle(color: Color(0xfff4d99b), fontSize: 12, fontWeight: FontWeight.w600))),
        ]),
        const SizedBox(height: 9),
        Text(unlimited ? 'Không giới hạn' : usageDuration(intValue(remaining)),
          style: const TextStyle(color: Colors.white, fontSize: 32, fontWeight: FontWeight.w700, height: 1.1)),
        const SizedBox(height: 18),
        if (!unlimited) ClipRRect(borderRadius: BorderRadius.circular(8), child: LinearProgressIndicator(
          value: progress, minHeight: 8, color: const Color(0xffb5e5bd), backgroundColor: const Color(0xff3f7771))),
        const SizedBox(height: 16),
        Row(children: [
          Expanded(child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            const Text('Đã tính vào hạn mức', style: TextStyle(color: Color(0xffd1ebe4), fontSize: 12)),
            const SizedBox(height: 4),
            Text(usageDuration(used), style: const TextStyle(color: Colors.white, fontSize: 17, fontWeight: FontWeight.w600)),
          ])),
          Expanded(child: Column(crossAxisAlignment: CrossAxisAlignment.end, children: [
            const Text('Hạn mức + bổ sung', style: TextStyle(color: Color(0xffd1ebe4), fontSize: 12)),
            const SizedBox(height: 4),
            Text(unlimited ? 'Không giới hạn' : '$allowance phút',
              style: const TextStyle(color: Colors.white, fontSize: 17, fontWeight: FontWeight.w600)),
          ])),
        ]),
      ]),
    );
  }

  Widget quickActions(PilotTv tv) {
    final locked = tv.state['manual_lock'] == true;
    final disabled = busy || !tv.online;
    final theme = Theme.of(context);
    return Card(child: Padding(padding: const EdgeInsets.all(16), child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch, children: [
        Text('Thêm giờ xem', style: theme.textTheme.titleSmall?.copyWith(fontWeight: FontWeight.w600)),
        const SizedBox(height: 10),
        Row(children: [
          for (final amount in [15, 30, 60]) ...[
            Expanded(child: FilledButton.tonal(onPressed: disabled ? null :
              () => confirm(tv, 'Thêm $amount phút', 'GRANT_MINUTES', {'minutes': amount}),
              child: Text('+$amount'))),
            if (amount != 60) const SizedBox(width: 8),
          ],
        ]),
        const SizedBox(height: 12),
        FilledButton.icon(onPressed: disabled ? null : () => confirm(tv,
          locked ? 'Bỏ tạm khóa' : 'Tạm khóa hôm nay', 'SET_MANUAL_LOCK', {'enabled': !locked}),
          icon: Icon(locked ? Icons.lock_open_rounded : Icons.lock_outline_rounded),
          label: Text(locked ? 'Bỏ tạm khóa' : 'Tạm khóa hôm nay')),
        const SizedBox(height: 6),
        Wrap(spacing: 8, runSpacing: 4, children: [
          OutlinedButton(onPressed: disabled ? null : () => confirm(tv, 'Không giới hạn hôm nay', 'FREE_TODAY'),
            child: const Text('Miễn hạn mức')),
          OutlinedButton(onPressed: disabled ? null : () => confirm(tv, 'Kết thúc nghỉ mắt', 'END_BREAK'),
            child: const Text('Kết thúc nghỉ')),
          TextButton.icon(onPressed: disabled ? null : () => confirm(tv, 'Đặt lại hạn mức', 'RESET_TODAY'),
            icon: const Icon(Icons.restart_alt), label: const Text('Đặt lại hôm nay')),
        ]),
      ],
    )));
  }

  Widget emptyState() => Card(child: Padding(padding: const EdgeInsets.all(28), child:
    Column(children: [
      const Icon(Icons.tv_rounded, size: 48, color: Color(0xff166b62)),
      const SizedBox(height: 16),
      Text('Chưa có thiết bị', style: Theme.of(context).textTheme.headlineSmall),
      const SizedBox(height: 8),
      const Text('Trên TV, bật Admin Mobile · Wi-Fi. Trên Phone, bắt đầu giới hạn rồi chọn Admin qua Wi-Fi. Quét QR để ghép nối.',
        textAlign: TextAlign.center),
      const SizedBox(height: 18),
      FilledButton.icon(onPressed: busy ? null : addTv, icon: const Icon(Icons.qr_code_scanner), label: const Text('Thêm thiết bị')),
    ]),
  ));

  Widget overview(PilotTv tv) {
    if(tv.isPhone) {
      final snapshot=tv.phoneSnapshot;
      return Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[
        deviceSelector(tv),const SizedBox(height:14),
        if(!tv.online) const Padding(padding:EdgeInsets.only(bottom:12),child:Text('Đang hiển thị dữ liệu cũ. Làm mới trước khi điều chỉnh.')),
        if(snapshot!=null) PhoneOverview(snapshot:snapshot,enabled:!busy&&tv.online&&snapshot.monitoring,
          onLimit:(budget)=>unawaited(editPhone(tv,budget,snapshot)),
          onGrant:(budget,minutes)=>unawaited(grantPhone(tv,budget,minutes,snapshot))),
        const SizedBox(height:12),
        Text('Phiên Wi-Fi tối đa 60 phút; có thể dừng trên Phone. Đồng bộ mỗi 20 giây khi Admin mở.',style:Theme.of(context).textTheme.bodySmall),
      ]);
    }
    final report = tv.report;
    return Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
      deviceSelector(tv),
      const SizedBox(height: 14),
      budgetCard(tv),
      const SizedBox(height: 16),
      if (report != null) ...[
        Card(child: Padding(padding: const EdgeInsets.all(16), child: Row(children: [
          const Icon(Icons.insights_rounded, size: 28, color: Color(0xff166b62)),
          const SizedBox(width: 14),
          Expanded(child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            Text(tv.reportFailed ? 'Thống kê lần cập nhật trước' : 'Xem được ghi nhận hôm nay',
              style: Theme.of(context).textTheme.labelLarge),
            Text(usageDuration(report.today.totalMs), style: Theme.of(context).textTheme.titleLarge?.copyWith(fontWeight: FontWeight.w700)),
            if (report.today.apps.isNotEmpty)
              Text('Nhiều nhất: ${report.today.apps.first.label}', maxLines: 1, overflow: TextOverflow.ellipsis),
          ])),
          IconButton(onPressed: () => setState(() => page = 1), icon: const Icon(Icons.chevron_right), tooltip: 'Xem thống kê'),
        ]))),
        const SizedBox(height: 18),
      ],
      Text('Điều khiển nhanh', style: Theme.of(context).textTheme.titleLarge?.copyWith(fontWeight: FontWeight.w700)),
      const SizedBox(height: 10),
      quickActions(tv),
      const SizedBox(height: 12),
      Text('Phiên Wi-Fi thử nghiệm có hiệu lực tối đa 60 phút. Làm mới tự động mỗi 20 giây khi đang mở Admin.',
        style: Theme.of(context).textTheme.bodySmall),
    ]);
  }

  Widget statistics(PilotTv tv) {
    if(tv.isPhone) {
      final snapshot=tv.phoneSnapshot;
      return Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[
        deviceSelector(tv),const SizedBox(height:16),
        if(!tv.online)const Padding(padding:EdgeInsets.only(bottom:12),child:Text('Dữ liệu từ lần cập nhật trước.')),
        if(snapshot!=null)PhoneReportPanel(snapshot:snapshot)
          else const Text('Chưa có thống kê Phone.'),
      ]);
    }
    return Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
      deviceSelector(tv),
      const SizedBox(height: 16),
      if (!tv.supportsReport)
        const Card(child: Padding(padding: EdgeInsets.all(20), child: Text('TV này đang dùng bản cũ chưa hỗ trợ báo cáo ứng dụng. Nâng cấp APK TV lên v0.2.0 để xem thống kê.')))
      else if (tv.report == null)
        Card(child: Padding(padding: const EdgeInsets.all(20), child: Column(children: [
          Text(tv.reportFailed ? 'Chưa tải được thống kê' : 'Chưa có báo cáo'),
          TextButton.icon(onPressed: busy ? null : () => refresh(tv), icon: const Icon(Icons.refresh), label: const Text('Thử lại')),
        ])))
      else ...[
        if (tv.reportFailed || !tv.online) Padding(padding: const EdgeInsets.only(bottom: 12), child:
          Text('Đang hiển thị dữ liệu cũ, cập nhật lúc ${timeLabel(tv.reportUpdatedAt ?? tv.lastSeen)}.',
            style: const TextStyle(color: Color(0xff9b6a28), fontWeight: FontWeight.w600))),
        ReportPanel(key: ValueKey(tv.endpoint.deviceId), report: tv.report!),
      ],
    ]);
  }

  Widget devices() {
    return Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
      Row(children: [
        Expanded(child: Text('${tvs.length} thiết bị đã ghép nối', style: Theme.of(context).textTheme.titleMedium)),
        FilledButton.icon(onPressed: busy ? null : addTv, icon: const Icon(Icons.add), label: const Text('Thêm thiết bị')),
      ]),
      const SizedBox(height: 14),
      for (final tv in tvs) ...[
        Card(child: Padding(padding: const EdgeInsets.all(14), child: Row(children: [
          Icon(tv.isPhone ? Icons.smartphone_rounded : Icons.tv_rounded, size: 32, color: const Color(0xff166b62)),
          const SizedBox(width: 12),
          Expanded(child: InkWell(onTap: busy ? null : () {
            setState(() { selectedId = tv.endpoint.deviceId; page = 0; });
            unawaited(refresh(tv, silent: true));
          }, child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            Text(tv.name, style: Theme.of(context).textTheme.titleMedium),
            Text(tv.endpoint.host, style: Theme.of(context).textTheme.bodySmall),
            const SizedBox(height: 5),
            connection(tv),
          ]))),
          IconButton(tooltip: 'Đổi tên thiết bị', onPressed: busy ? null : () => rename(tv), icon: const Icon(Icons.edit_outlined)),
          PopupMenuButton<String>(enabled: !busy,
            onSelected: (action) {
              if (action == 'refresh') unawaited(refresh(tv));
              if (action == 'remove') setState(() {
                tvs.remove(tv);
                if (selectedId == tv.endpoint.deviceId) selectedId = tvs.isEmpty ? null : tvs.first.endpoint.deviceId;
              });
            }, itemBuilder: (_) => const [
              PopupMenuItem(value: 'refresh', child: Text('Làm mới')),
              PopupMenuItem(value: 'remove', child: Text('Bỏ khỏi danh sách')),
            ]),
        ]))),
        const SizedBox(height: 10),
      ],
      Text('Bỏ khỏi danh sách chỉ xóa phiên trên điện thoại. Dừng quyền điều khiển tại TV hoặc Phone.',
        style: Theme.of(context).textTheme.bodySmall),
    ]);
  }

  @override
  Widget build(BuildContext context) {
    final tv = selected;
    final headings = ['Tổng quan', 'Thống kê', 'Thiết bị'];
    return Scaffold(
      appBar: AppBar(title: Text(headings[page], style: const TextStyle(fontWeight: FontWeight.w700)),
        actions: [
          IconButton(onPressed: busy || tv == null ? null : () => refresh(tv),
            tooltip: 'Làm mới', icon: const Icon(Icons.refresh_rounded)),
          IconButton(onPressed: busy ? null : addTv,
            tooltip: 'Thêm thiết bị', icon: const Icon(Icons.qr_code_scanner_rounded)),
          const SizedBox(width: 6),
        ]),
      bottomNavigationBar: NavigationBar(selectedIndex: page,
        onDestinationSelected: (index) => setState(() => page = index),
        destinations: const [
          NavigationDestination(icon: Icon(Icons.dashboard_outlined), selectedIcon: Icon(Icons.dashboard_rounded), label: 'Tổng quan'),
          NavigationDestination(icon: Icon(Icons.bar_chart_outlined), selectedIcon: Icon(Icons.bar_chart_rounded), label: 'Thống kê'),
          NavigationDestination(icon: Icon(Icons.tv_outlined), selectedIcon: Icon(Icons.tv_rounded), label: 'Thiết bị'),
        ]),
      body: SafeArea(child: RefreshIndicator(onRefresh: () async { if (tv != null) await refresh(tv); },
        child: ListView(physics: const AlwaysScrollableScrollPhysics(), padding: const EdgeInsets.fromLTRB(16, 8, 16, 24),
          children: [
            if (busy) const Padding(padding: EdgeInsets.only(bottom: 12), child: LinearProgressIndicator()),
            if (message != null) Padding(padding: const EdgeInsets.only(bottom: 12), child: Text(message!,
                style: TextStyle(color: Theme.of(context).colorScheme.primary, fontWeight: FontWeight.w500))),
            if (tv == null) emptyState()
            else if (page == 0) overview(tv)
            else if (page == 1) statistics(tv)
            else devices(),
          ],
        ),
      )),
    );
  }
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
        const Padding(padding: EdgeInsets.all(16), child: Text('Đưa camera vào mã QR đang hiển thị trên TV hoặc Phone. Không quét mã từ người khác.')),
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
