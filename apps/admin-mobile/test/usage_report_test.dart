import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:nhac_con_admin_mobile/usage_report.dart';
import 'package:nhac_con_admin_mobile/usage_widgets.dart';

Map<String, dynamic> fixture() => {
  'report_v': 1,
  'since': '2026-12-29',
  'days': [
    for (var d = 24; d <= 30; d++) {
      'date': '2026-12-$d',
      'ms': d < 29 ? null : d == 29 ? 60000 : 120000,
    }
  ],
  'today': {'total_ms': 120000, 'other_ms': 30000, 'apps': [
    {'label': 'YouTube', 'package': 'com.example.video', 'ms': 90000}
  ]},
  'week': {'total_ms': 180000, 'other_ms': 30000, 'apps': [
    {'label': 'YouTube', 'package': 'com.example.video', 'ms': 150000}
  ]},
};

void main() {
  test('decode seven days, unknown dates and separate other totals', () {
    final report = UsageReport.decode(fixture());
    expect(report.days.first.ms, isNull);
    expect(report.today.totalMs, 120000);
    expect(report.week.totalMs, 180000);
    expect(report.today.apps.single.label, 'YouTube');
    expect(report.today.otherMs, 30000);
  });
  test('reject wrong version, days, negative time and invalid totals', () {
    expect(() => UsageReport.decode(fixture()..['report_v'] = 2), throwsFormatException);
    final badDate = fixture();
    badDate['days'][0]['date'] = '2026-12-23';
    expect(() => UsageReport.decode(badDate), throwsFormatException);
    final negative = fixture();
    negative['today']['apps'][0]['ms'] = -1;
    expect(() => UsageReport.decode(negative), throwsFormatException);
    final totals = fixture();
    totals['today']['total_ms'] = 2;
    expect(() => UsageReport.decode(totals), throwsFormatException);
  });
  test('seconds and minutes are readable', () {
    expect(usageDuration(0), '0 phút');
    expect(usageDuration(500), '< 1 giây');
    expect(usageDuration(19000), '19 giây');
    expect(usageDuration(4200000), '1 giờ 10 phút');
  });
  testWidgets('today and weekly report show measured values and other apps', (tester) async {
    await tester.pumpWidget(MaterialApp(home: Scaffold(body: ListView(children: [
      ReportPanel(report: UsageReport.decode(fixture())),
    ]))));
    expect(find.text('Thời gian ghi nhận hôm nay'), findsOneWidget);
    expect(find.text('2 phút'), findsOneWidget);
    await tester.tap(find.text('7 ngày'));
    await tester.pumpAndSettle();
    expect(find.text('Thời gian ghi nhận 7 ngày'), findsOneWidget);
    expect(find.text('3 phút'), findsOneWidget);
    await tester.scrollUntilVisible(find.text('Ứng dụng khác'), 150);
    expect(find.text('YouTube'), findsOneWidget);
    expect(find.text('Ứng dụng khác'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
