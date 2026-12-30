// Strict decoding of the opt-in Phone LAN report. Never accept arbitrary
// installed-app inventories or unbounded/malformed duration payloads.
enum PhoneGroup {
  game('GAME','Trò chơi'),
  social('SOCIAL','Mạng xã hội'),
  video('VIDEO','Video giải trí');
  final String wire, label;
  const PhoneGroup(this.wire,this.label);
}

class PhoneBudget {
  final PhoneGroup group;
  final int base, bonus, limit, used, remaining;
  const PhoneBudget(this.group,this.base,this.bonus,this.limit,this.used,this.remaining);
}

class PhoneDay {
  final String date;
  final bool recorded;
  final int total;
  final Map<PhoneGroup,int> groups;
  const PhoneDay(this.date,this.recorded,this.total,this.groups);
}

class PhoneAppUsage {
  final String label;
  final int ms;
  const PhoneAppUsage(this.label,this.ms);
}

class PhoneSnapshot {
  final String date;
  final int revision, total, other;
  final bool monitoring;
  final Map<PhoneGroup,PhoneBudget> budgets;
  final List<PhoneDay> days;
  final List<PhoneAppUsage> apps;
  const PhoneSnapshot(this.date,this.revision,this.monitoring,this.budgets,this.days,this.total,this.other,this.apps);

  static const maxDay = 86400000;

  static Map<String,dynamic> _map(dynamic raw) {
    if (raw is! Map<String,dynamic>) throw const FormatException('Phone: object');
    return raw;
  }

  static List<dynamic> _list(dynamic raw,int max) {
    if (raw is! List || raw.length>max) throw const FormatException('Phone: list');
    return raw;
  }

  static int _int(dynamic raw,int max) {
    if (raw is! int || raw<0 || raw>max) throw const FormatException('Phone: number');
    return raw;
  }

  static DateTime _date(dynamic raw) {
    if (raw is! String || !RegExp(r'^\d{4}-\d{2}-\d{2}$').hasMatch(raw)) {
      throw const FormatException('Phone: date');
    }
    final dt=DateTime.tryParse('${raw}T00:00:00Z');
    if(dt==null || dt.toIso8601String().substring(0,10)!=raw) {
      throw const FormatException('Phone: date');
    }
    return dt;
  }

  static PhoneGroup _group(dynamic raw) {
    for(final g in PhoneGroup.values) {
      if(g.wire==raw) return g;
    }
    throw const FormatException('Phone: group');
  }

  static PhoneSnapshot decode(Map<String,dynamic> data) {
    if(data['device_kind']!='phone'||data['phone_v']!=1||data['monitoring'] is! bool) {
      throw const FormatException('Phone: version');
    }
    final end=_date(data['date']);
    final revision=_int(data['revision'],9007199254740991);
    final budgets=<PhoneGroup,PhoneBudget>{};
    for(final raw in _list(data['groups'],3)){
      final b=_map(raw);
      final g=_group(b['group']);
      if(budgets.containsKey(g)) throw const FormatException('Phone: duplicate group');
      final base=_int(b['base_min'],1440),bonus=_int(b['bonus_min'],1440);
      final effective=_int(b['limit_min'],1440),used=_int(b['used_ms'],maxDay);
      final remaining=_int(b['remaining_ms'],maxDay);
      if(effective!=(base+bonus).clamp(0,1440)||remaining!=(effective*60000-used).clamp(0,maxDay)) {
        throw const FormatException('Phone: budget');
      }
      budgets[g]=PhoneBudget(g,base,bonus,effective,used,remaining);
    }
    if(budgets.length!=3) throw const FormatException('Phone: groups');
    final days=<PhoneDay>[];
    for(final raw in _list(data['days'],7)){
      final d=_map(raw);
      if(_date(d['date'])!=end.subtract(Duration(days:6-days.length))||d['recorded'] is! bool) {
        throw const FormatException('Phone: day sequence');
      }
      final values=_map(d['groups']);
      if(values.length!=3) throw const FormatException('Phone: day groups');
      final groups={for(final g in PhoneGroup.values)g:_int(values[g.wire],maxDay)};
      final total=_int(d['total_ms'],maxDay);
      if(groups.values.fold<int>(0,(a,b)=>a+b)!=total||(!d['recorded']&&total!=0)) {
        throw const FormatException('Phone: day total');
      }
      days.add(PhoneDay(d['date'] as String,d['recorded'] as bool,total,Map.unmodifiable(groups)));
    }
    if(days.length!=7||PhoneGroup.values.any((g)=>days.last.groups[g]!=budgets[g]!.used)) {
      throw const FormatException('Phone: today groups');
    }
    final today=_map(data['today']);
    final total=_int(today['total_ms'],maxDay),other=_int(today['other_ms'],maxDay);
    final apps=<PhoneAppUsage>[];
    for(final raw in _list(today['apps'],10)){
      final a=_map(raw);
      final label=a['label'];
      if(label is! String||label.trim().isEmpty||label.runes.length>40||
          label.runes.any((r)=>r<32||(r>=127&&r<=159))) {
        throw const FormatException('Phone: app label');
      }
      final ms=_int(a['ms'],maxDay);
      if(ms==0) throw const FormatException('Phone: app duration');
      apps.add(PhoneAppUsage(label,ms));
    }
    if(total!=days.last.total||apps.fold<int>(other,(a,b)=>a+b.ms)!=total) {
      throw const FormatException('Phone: apps total');
    }
    return PhoneSnapshot(data['date'] as String,revision,data['monitoring'] as bool,
        Map.unmodifiable(budgets),List.unmodifiable(days),total,other,List.unmodifiable(apps));
  }
}
