import 'dart:math' as math;
import 'package:flutter/material.dart';
import 'usage_report.dart';

class ReportPanel extends StatefulWidget {
  final UsageReport report;
  const ReportPanel({super.key, required this.report});
  @override
  State<ReportPanel> createState() => _ReportPanelState();
}

class _ReportPanelState extends State<ReportPanel> {
  bool week = false;

  @override
  Widget build(BuildContext context) {
    final report = widget.report;
    final data = week ? report.week : report.today;
    final theme = Theme.of(context);
    return Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
      SegmentedButton<bool>(
        segments: const [
          ButtonSegment(value: false, label: Text('Hôm nay')),
          ButtonSegment(value: true, label: Text('7 ngày')),
        ],
        selected: {week},
        onSelectionChanged: (selection) => setState(() => week = selection.first),
      ),
      const SizedBox(height: 14),
      Card(child: Padding(padding: const EdgeInsets.all(20), child: Column(
        crossAxisAlignment: CrossAxisAlignment.start, children: [
          Text(week ? 'Thời gian ghi nhận 7 ngày' : 'Thời gian ghi nhận hôm nay',
              style: theme.textTheme.labelLarge),
          const SizedBox(height: 8),
          Text(usageDuration(data.totalMs), style: theme.textTheme.headlineLarge?.copyWith(
            fontWeight: FontWeight.w700, color: theme.colorScheme.primary)),
          const SizedBox(height: 5),
          Text('Các ứng dụng đã chọn quản lý', style: theme.textTheme.bodySmall),
        ],
      ))),
      const SizedBox(height: 14),
      Card(child: Padding(padding: const EdgeInsets.fromLTRB(16, 18, 16, 12), child: Column(
        crossAxisAlignment: CrossAxisAlignment.start, children: [
          Text('Lịch sử 7 ngày', style: theme.textTheme.titleMedium?.copyWith(fontWeight: FontWeight.w700)),
          const SizedBox(height: 4),
          Text('Theo ngày địa phương của TV', style: theme.textTheme.bodySmall),
          const SizedBox(height: 20),
          UsageWeekChart(days: report.days),
          const SizedBox(height: 8),
          Text('—: chưa có dữ liệu. 0 phút: không ghi nhận sử dụng.', style: theme.textTheme.bodySmall),
        ],
      ))),
      const SizedBox(height: 20),
      Text('Ứng dụng sử dụng nhiều nhất', style: theme.textTheme.titleLarge?.copyWith(fontWeight: FontWeight.w700)),
      const SizedBox(height: 10),
      UsageAppList(data: data),
      const SizedBox(height: 14),
      Text('Báo cáo chỉ ghi các khoảng thời gian ứng dụng được quản lý đang sử dụng; không phải toàn bộ thời gian bật màn hình. Đặt lại hạn mức không xóa lịch sử này.',
          style: theme.textTheme.bodySmall),
    ]);
  }
}

class UsageWeekChart extends StatelessWidget {
  final List<UsageDay> days;
  const UsageWeekChart({super.key, required this.days});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final maxMs = days.fold<int>(1, (value, day) => math.max(value, day.ms ?? 0));
    return SizedBox(height: 178, child: Row(
      crossAxisAlignment: CrossAxisAlignment.end,
      children: [
        for (var i = 0; i < days.length; i++)
          Expanded(child: Padding(padding: const EdgeInsets.symmetric(horizontal: 2), child:
            Tooltip(message: '${days[i].date}: ${days[i].ms == null ? 'Chưa có dữ liệu' : usageDuration(days[i].ms!)}',
              child: Column(mainAxisAlignment: MainAxisAlignment.end, children: [
                Text(days[i].ms == null ? '—' : compactUsage(days[i].ms!),
                  maxLines: 1, style: theme.textTheme.labelSmall?.copyWith(fontWeight: FontWeight.w600)),
                const SizedBox(height: 5),
                Container(height: 116, width: 21,
                  alignment: Alignment.bottomCenter,
                  decoration: BoxDecoration(color: theme.colorScheme.surfaceContainerHighest,
                    borderRadius: BorderRadius.circular(8)),
                  child: days[i].ms == null ? const SizedBox.shrink() :
                    FractionallySizedBox(heightFactor: ((days[i].ms ?? 0) / maxMs).clamp(0.025, 1.0).toDouble(),
                      widthFactor: 1,
                      child: DecoratedBox(decoration: BoxDecoration(
                        color: i == days.length - 1 ? theme.colorScheme.primary : theme.colorScheme.tertiary,
                        borderRadius: BorderRadius.circular(8))))),
                const SizedBox(height: 7),
                Text(reportDayLabel(days[i].date), style: theme.textTheme.labelSmall),
              ]),
            ),
          )),
      ],
    ));
  }
}

class UsageAppList extends StatelessWidget {
  final UsageBreakdown data;
  const UsageAppList({super.key, required this.data});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = [
      theme.colorScheme.primary,
      const Color(0xff447eab),
      const Color(0xffb77a36),
      const Color(0xff7467a6),
    ];
    Widget entry(String name, String? pkg, int ms, int index) {
      final ratio = data.totalMs == 0 ? 0.0 : ms / data.totalMs;
      final color = colors[index % colors.length];
      return Padding(padding: const EdgeInsets.symmetric(vertical: 10), child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Container(width: 40, height: 40,
            decoration: BoxDecoration(color: color.withAlpha(25), borderRadius: BorderRadius.circular(12)),
            child: Icon(pkg == null ? Icons.more_horiz : Icons.apps_rounded, color: color, size: 21)),
          const SizedBox(width: 12),
          Expanded(child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            Row(children: [
              Expanded(child: Text(name, maxLines: 1, overflow: TextOverflow.ellipsis,
                style: theme.textTheme.titleSmall?.copyWith(fontWeight: FontWeight.w600))),
              const SizedBox(width: 8),
              Text(usageDuration(ms), style: theme.textTheme.titleSmall?.copyWith(fontWeight: FontWeight.w700)),
            ]),
            if (pkg != null) Text(pkg, maxLines: 1, overflow: TextOverflow.ellipsis,
              style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant)),
            const SizedBox(height: 8),
            ClipRRect(borderRadius: BorderRadius.circular(5), child:
              LinearProgressIndicator(value: ratio.clamp(0.0, 1.0).toDouble(), minHeight: 6,
                color: color, backgroundColor: theme.colorScheme.surfaceContainerHighest)),
          ])),
        ],
      ));
    }
    if (data.totalMs == 0) {
      return const Card(child: Padding(padding: EdgeInsets.all(22), child: Column(children: [
        Icon(Icons.bar_chart_rounded, size: 32),
        SizedBox(height: 8),
        Text('Chưa ghi nhận thời gian sử dụng', textAlign: TextAlign.center),
        SizedBox(height: 6),
        Text('Mở một ứng dụng đã chọn quản lý trên TV, sau đó làm mới.',
          textAlign: TextAlign.center),
      ])));
    }
    return Card(child: Padding(padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 6), child:
      Column(children: [
        for (var i = 0; i < data.apps.length; i++) ...[
          entry(data.apps[i].label, data.apps[i].package, data.apps[i].ms, i),
          if (i < data.apps.length - 1 || data.otherMs > 0) const Divider(height: 1),
        ],
        if (data.otherMs > 0) entry('Ứng dụng khác', null, data.otherMs, data.apps.length),
      ]),
    ));
  }
}
