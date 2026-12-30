import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:nhac_con_admin_mobile/lan_pilot.dart';
import 'package:nhac_con_admin_mobile/phone_snapshot.dart';
import 'package:nhac_con_admin_mobile/phone_widgets.dart';

Map<String,dynamic> fixture()=> {
  'device_kind':'phone','phone_v':1,'date':'2026-12-30','revision':3,'monitoring':true,
  'groups':[
    for(final g in PhoneGroup.values){
      'group':g.wire,'base_min':60,'bonus_min':g==PhoneGroup.game?15:0,
      'limit_min':g==PhoneGroup.game?75:60,'used_ms':g==PhoneGroup.game?120000:0,
      'remaining_ms':g==PhoneGroup.game?4380000:3600000,
    }
  ],
  'days':[
    for(int i=24;i<=30;i++){'date':'2026-12-$i','recorded':i==30,'total_ms':i==30?120000:0,
      'groups':{'GAME':i==30?120000:0,'SOCIAL':0,'VIDEO':0}}
  ],
  'today':{'total_ms':120000,'other_ms':30000,'apps':[{'label':'Game mẫu','ms':90000}]},
};

void main(){
  test('Phone and legacy TV QR are distinct and restricted to LAN',(){
    final pin=List.filled(64,'a').join(),token=List.filled(43,'b').join();
    const id='8a9bb13b-376e-45d6-a5f2-4d1a7ab118ff';
    final qr='ncphone1|192.168.1.2|1245|$pin|$token|$id';
    expect(PilotInvite.parse(qr).isPhone,isTrue);
    expect(PilotInvite.parse(qr.replaceFirst('ncphone1','nc1')).isPhone,isFalse);
    expect(()=>PilotInvite.parse(qr.replaceFirst('192.168.1.2','8.8.8.8')),throwsFormatException);
  });
  test('group quota, bonus, today and seven-day total validated',(){
    final state=PhoneSnapshot.decode(fixture());
    expect(state.budgets[PhoneGroup.game]!.base,60);
    expect(state.budgets[PhoneGroup.game]!.bonus,15);
    expect(state.total,120000);expect(state.days.length,7);
    expect(state.apps.single.label,'Game mẫu');expect(state.other,30000);
  });
  test('reject malformed budgets and totals',(){
    var bad=fixture();bad['groups'][0]['remaining_ms']=99;
    expect(()=>PhoneSnapshot.decode(bad),throwsFormatException);
    bad=fixture();bad['days'][0]['date']='2026-12-25';
    expect(()=>PhoneSnapshot.decode(bad),throwsFormatException);
    bad=fixture();bad['today']['other_ms']=0;
    expect(()=>PhoneSnapshot.decode(bad),throwsFormatException);
    bad=fixture();bad['groups'][1]['group']='GAME';
    expect(()=>PhoneSnapshot.decode(bad),throwsFormatException);
  });
  testWidgets('phone controls send correct group and grant amount',(tester)async{
    PhoneGroup? group;int? amount;
    await tester.pumpWidget(MaterialApp(home:Scaffold(body:ListView(children:[
      PhoneOverview(snapshot:PhoneSnapshot.decode(fixture()),enabled:true,onLimit:(b)=>group=b.group,
          onGrant:(b,n){group=b.group;amount=n;}),
    ]))));
    expect(find.text('Trò chơi'),findsOneWidget);
    await tester.tap(find.byTooltip('Đổi hạn mức Trò chơi'));expect(group,PhoneGroup.game);
    await tester.tap(find.text('+15 phút').first);expect(group,PhoneGroup.game);expect(amount,15);
    expect(tester.takeException(),isNull);
  });
  testWidgets('phone report displays approved app and unrecorded days',(tester)async{
    await tester.pumpWidget(MaterialApp(home:Scaffold(body:ListView(children:[PhoneReportPanel(snapshot:PhoneSnapshot.decode(fixture()))]))));
    expect(find.text('7 ngày gần nhất'),findsOneWidget);
    await tester.scrollUntilVisible(find.text('Game mẫu'),120);
    expect(find.text('Game mẫu'),findsOneWidget);
    expect(tester.takeException(),isNull);
  });
}
