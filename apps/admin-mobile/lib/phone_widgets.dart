import 'package:flutter/material.dart';
import 'phone_snapshot.dart';
import 'usage_report.dart';

const _phoneColors = {
  PhoneGroup.game: Color(0xff7560b7),
  PhoneGroup.social: Color(0xff347bc3),
  PhoneGroup.video: Color(0xffc98232),
};
const _phoneIcons = {
  PhoneGroup.game: Icons.sports_esports_rounded,
  PhoneGroup.social: Icons.forum_rounded,
  PhoneGroup.video: Icons.play_circle_outline_rounded,
};

class PhoneOverview extends StatelessWidget {
  final PhoneSnapshot snapshot;
  final bool enabled;
  final void Function(PhoneBudget) onLimit;
  final void Function(PhoneBudget,int) onGrant;
  const PhoneOverview({super.key,required this.snapshot,required this.enabled,required this.onLimit,required this.onGrant});

  @override
  Widget build(BuildContext context) {
    return Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[
      Container(padding:const EdgeInsets.all(22),
        decoration:BoxDecoration(color:const Color(0xff164e49),borderRadius:BorderRadius.circular(24)),
        child:Column(crossAxisAlignment:CrossAxisAlignment.start,children:[
          const Text('Tổng thời gian ghi nhận hôm nay',style:TextStyle(color:Color(0xffd1ebe4))),
          const SizedBox(height:8),
          Text(usageDuration(snapshot.total),style:const TextStyle(color:Colors.white,fontSize:32,fontWeight:FontWeight.w700)),
          const SizedBox(height:10),
          Text(snapshot.monitoring?'Giới hạn đang hoạt động':'Giới hạn chưa hoạt động',style:const TextStyle(color:Color(0xffd1ebe4))),
          const SizedBox(height:6),
          Text(snapshot.date,style:const TextStyle(color:Color(0xffd1ebe4),fontSize:12)),
        ])),
      const SizedBox(height:16),
      for(final group in PhoneGroup.values)...[
        _budgetCard(context,snapshot.budgets[group]!),
        const SizedBox(height:12),
      ],
      Text('Đổi hạn mức = áp dụng hằng ngày. Cộng giờ = chỉ hôm nay. Các app có hạn mức riêng vẫn giữ giới hạn đó.',
        style:Theme.of(context).textTheme.bodySmall),
    ]);
  }

  Widget _budgetCard(BuildContext context,PhoneBudget budget){
    final group=budget.group;
    final color=_phoneColors[group]!;
    final progress=budget.limit==0?1.0:(budget.used/(budget.limit*60000)).clamp(0.0,1.0).toDouble();
    return Card(child:Padding(padding:const EdgeInsets.all(16),child:Column(
      crossAxisAlignment:CrossAxisAlignment.stretch,children:[
        Row(children:[
          Container(padding:const EdgeInsets.all(10),decoration:BoxDecoration(color:color.withValues(alpha:.12),borderRadius:BorderRadius.circular(14)),
            child:Icon(_phoneIcons[group],color:color)),
          const SizedBox(width:12),
          Expanded(child:Column(crossAxisAlignment:CrossAxisAlignment.start,children:[
            Text(group.label,style:const TextStyle(fontWeight:FontWeight.w700,fontSize:17)),
            Text('Gốc ${budget.base} phút · Thêm ${budget.bonus} phút',style:Theme.of(context).textTheme.bodySmall),
          ])),
          IconButton(tooltip:'Đổi hạn mức ${group.label}',onPressed:enabled?()=>onLimit(budget):null,icon:const Icon(Icons.edit_outlined)),
        ]),
        const SizedBox(height:14),
        Text('Còn ${usageDuration(budget.remaining)}',style:TextStyle(color:color,fontSize:23,fontWeight:FontWeight.w700)),
        const SizedBox(height:4),
        Text('Đã dùng ${usageDuration(budget.used)} / ${budget.limit} phút'),
        const SizedBox(height:10),
        ClipRRect(borderRadius:BorderRadius.circular(8),child:LinearProgressIndicator(value:progress,minHeight:8,color:color)),
        const SizedBox(height:10),
        Row(children:[
          Expanded(child:FilledButton.tonal(onPressed:enabled&&budget.limit<=1425?()=>onGrant(budget,15):null,child:const Text('+15 phút'))),
          const SizedBox(width:8),
          Expanded(child:FilledButton.tonal(onPressed:enabled&&budget.limit<=1410?()=>onGrant(budget,30):null,child:const Text('+30 phút'))),
        ]),
      ])));
  }
}

class PhoneReportPanel extends StatelessWidget {
  final PhoneSnapshot snapshot;
  const PhoneReportPanel({super.key,required this.snapshot});
  @override
  Widget build(BuildContext context){
    final max=snapshot.days.fold<int>(1,(m,d)=>d.total>m?d.total:m);
    return Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[
      Card(child:Padding(padding:const EdgeInsets.all(16),child:Column(crossAxisAlignment:CrossAxisAlignment.start,children:[
        Text('7 ngày gần nhất',style:Theme.of(context).textTheme.titleLarge),
        const SizedBox(height:12),
        Wrap(spacing:12,runSpacing:6,children:[
          for(final g in PhoneGroup.values) Row(mainAxisSize:MainAxisSize.min,children:[
            Container(width:10,height:10,decoration:BoxDecoration(color:_phoneColors[g],shape:BoxShape.circle)),
            const SizedBox(width:5),Text(g.label,style:const TextStyle(fontSize:12)),
          ]),
        ]),
        const SizedBox(height:16),
        for(final d in snapshot.days)Padding(padding:const EdgeInsets.only(bottom:12),child:Row(children:[
          SizedBox(width:52,child:Text(d.date.substring(5).replaceAll('-','/'))),
          Expanded(child:d.recorded?LayoutBuilder(builder:(context,c)=>Row(children:[
            for(final g in PhoneGroup.values)if(d.groups[g]!>0)Container(width:c.maxWidth*d.groups[g]!/max,height:12,color:_phoneColors[g]),
          ])):const Text('Chưa có dữ liệu',style:TextStyle(fontSize:12))),
          const SizedBox(width:8),
          SizedBox(width:78,child:Text(d.recorded?usageDuration(d.total):'—',textAlign:TextAlign.end,style:const TextStyle(fontSize:12))),
        ])),
      ]))),
      const SizedBox(height:14),
      Card(child:Padding(padding:const EdgeInsets.all(16),child:Column(crossAxisAlignment:CrossAxisAlignment.start,children:[
        Text('Ứng dụng hôm nay',style:Theme.of(context).textTheme.titleLarge),
        const SizedBox(height:8),
        Text('Tổng ${usageDuration(snapshot.total)}'),
        const SizedBox(height:12),
        if(snapshot.apps.isEmpty&&snapshot.other==0)const Text('Chưa ghi nhận thời gian ứng dụng.'),
        for(final app in snapshot.apps)_appRow(context,app.label,app.ms),
        if(snapshot.other>0)_appRow(context,'Ứng dụng khác',snapshot.other),
      ]))),
      const SizedBox(height:10),
      Text('Chỉ báo cáo thời lượng app đã được xác nhận, không phải toàn bộ thời gian dùng điện thoại.',
        style:Theme.of(context).textTheme.bodySmall),
    ]);
  }
  Widget _appRow(BuildContext context,String label,int usage)=>Padding(padding:const EdgeInsets.only(bottom:12),child:Column(children:[
    Row(children:[Expanded(child:Text(label,maxLines:2,overflow:TextOverflow.ellipsis)),Text(usageDuration(usage))]),
    const SizedBox(height:5),
    LinearProgressIndicator(value:snapshot.total==0?0.0:usage/snapshot.total,minHeight:5),
  ]));
}
