// Schema for the authenticated, bounded v1 viewing report.
class UsageDay {
  final String date;
  final int? ms;
  const UsageDay(this.date, this.ms);
}

class AppUsage {
  final String label, package;
  final int ms;
  const AppUsage(this.label, this.package, this.ms);
}

class UsageBreakdown {
  final int totalMs, otherMs;
  final List<AppUsage> apps;
  const UsageBreakdown(this.totalMs, this.otherMs, this.apps);

  static UsageBreakdown decode(dynamic raw) {
    if (raw is! Map<String, dynamic>) throw const FormatException('Invalid breakdown');
    final total = usageMs(raw['total_ms']);
    final other = usageMs(raw['other_ms']);
    final list = raw['apps'];
    if (list is! List || list.length > 10) throw const FormatException('Invalid app list');
    final ids = <String>{};
    final apps = <AppUsage>[];
    for (final item in list) {
      if (item is! Map<String, dynamic>) throw const FormatException('Invalid app row');
      final label = item['label'];
      final pkg = item['package'];
      if (label is! String || label.isEmpty || label.length > 40 ||
          pkg is! String || pkg.length > 160 ||
          !RegExp(r'^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+$').hasMatch(pkg) ||
          !ids.add(pkg)) {
        throw const FormatException('Invalid app identity');
      }
      final ms = usageMs(item['ms']);
      if (ms == 0 || (apps.isNotEmpty && ms > apps.last.ms)) {
        throw const FormatException('Invalid app order');
      }
      apps.add(AppUsage(label, pkg, ms));
    }
    if (apps.fold<int>(other, (n, app) => n + app.ms) != total) {
      throw const FormatException('Report totals do not match');
    }
    return UsageBreakdown(total, other, List.unmodifiable(apps));
  }
}

int usageMs(dynamic value) {
  // Generous bound for seven days and possible clock corrections; never accept
  // negative, fractional or unbounded server values.
  if (value is! int || value < 0 || value > 2 * 7 * 86400000) {
    throw const FormatException('Invalid duration');
  }
  return value;
}

DateTime parseReportDate(dynamic value) {
  if (value is! String || !RegExp(r'^\d{4}-\d{2}-\d{2}$').hasMatch(value)) {
    throw const FormatException('Invalid day');
  }
  final date = DateTime.tryParse('${value}T00:00:00Z');
  if (date == null || date.toIso8601String().substring(0, 10) != value) {
    throw const FormatException('Invalid calendar day');
  }
  return date;
}

class UsageReport {
  final List<UsageDay> days;
  final UsageBreakdown today, week;
  final String? since;
  const UsageReport(this.days, this.today, this.week, this.since);

  static UsageReport decode(Map<String, dynamic> raw) {
    if (raw['report_v'] != 1) throw const FormatException('Unsupported report version');
    final entries = raw['days'];
    if (entries is! List || entries.length != 7) throw const FormatException('Invalid seven days');
    final days = <UsageDay>[];
    DateTime? previous;
    for (final entry in entries) {
      if (entry is! Map<String, dynamic>) throw const FormatException('Invalid day entry');
      final date = parseReportDate(entry['date']);
      if (previous != null && date.difference(previous).inDays != 1) {
        throw const FormatException('Nonconsecutive days');
      }
      previous = date;
      days.add(UsageDay(entry['date'] as String, entry['ms'] == null ? null : usageMs(entry['ms'])));
    }
    final today = UsageBreakdown.decode(raw['today']);
    final week = UsageBreakdown.decode(raw['week']);
    if ((days.last.ms ?? 0) != today.totalMs ||
        days.fold<int>(0, (n, d) => n + (d.ms ?? 0)) != week.totalMs) {
      throw const FormatException('Report daily totals do not match');
    }
    final since = raw['since'];
    if (since != null) parseReportDate(since);
    return UsageReport(List.unmodifiable(days), today, week, since as String?);
  }
}

String usageDuration(int ms, {bool seconds = true}) {
  final s = ms ~/ 1000;
  final hours = s ~/ 3600;
  final mins = (s ~/ 60) % 60;
  if (hours > 0) return mins == 0 ? '$hours giờ' : '$hours giờ $mins phút';
  if (mins > 0) return '$mins phút';
  if (ms > 0 && seconds) return s > 0 ? '$s giây' : '< 1 giây';
  return '0 phút';
}

String compactUsage(int ms) {
  final m = ms ~/ 60000;
  if (m >= 60) {
    return m % 60 == 0 ? '${m ~/ 60}g' : '${m ~/ 60}g${m % 60}p';
  }
  if (m == 0 && ms > 0) return '<1p';
  return '${m}p';
}

String reportDayLabel(String date) => '${date.substring(8, 10)}/${date.substring(5, 7)}';
