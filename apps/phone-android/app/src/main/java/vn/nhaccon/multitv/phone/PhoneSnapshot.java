package vn.nhaccon.multitv.phone;

import android.content.Context;
import org.json.*;
import java.time.LocalDate;
import java.util.*;

final class PhoneSnapshot {
    /** Only reports already-measured approved-app duration, never an installed-app inventory. */
    static JSONObject create(Context context, String id, PhoneStore store) throws JSONException {
        LocalDate today=LocalDate.now();store.prune();
        Ledger.Day data=store.ledger.day(today);
        JSONArray groups=new JSONArray(),days=new JSONArray(),apps=new JSONArray();
        for(Policy.Group g:Policy.Group.values()) {
            long used=data.group(g);
            int base=store.limit(g),bonus=store.bonus(today,g),effective=store.effectiveLimit(today,g);
            groups.put(new JSONObject().put("group",g.name()).put("base_min",base).put("bonus_min",bonus)
                    .put("limit_min",effective).put("used_ms",used).put("remaining_ms",Math.max(0,Policy.budgetMillis(effective)-used)));
        }
        for(int i=6;i>=0;i--) {
            LocalDate day=today.minusDays(i);
            Ledger.Day d=store.ledger.day(day);
            JSONObject dayGroups=new JSONObject();
            for(Policy.Group g:Policy.Group.values())dayGroups.put(g.name(),d.group(g));
            days.put(new JSONObject().put("date",day.toString()).put("recorded",store.ledger.days.containsKey(day))
                    .put("total_ms",d.total()).put("groups",dayGroups));
        }
        Map<String,Catalog.Item> catalog;
        try {catalog=Catalog.scan(context);}catch(RuntimeException ignored){catalog=Collections.emptyMap();}
        List<Map.Entry<String,Long>> ranked=new ArrayList<>(data.apps().entrySet());
        ranked.sort(Map.Entry.<String,Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()));
        long other=data.total(); int count=0;
        for(Map.Entry<String,Long> e:ranked) {
            if(count>=10)break;
            if(e.getKey().equals("_other")||e.getValue()<=0)continue;
            Catalog.Item item=catalog.get(e.getKey());
            String raw=item==null?"Ứng dụng đã gỡ hoặc không còn được nhìn thấy":item.label;
            String clean=raw.replaceAll("[\\p{Cc}\\p{Cf}]","").trim();
            int[] points=clean.codePoints().limit(40).toArray();
            String label=points.length==0?"Ứng dụng":new String(points,0,points.length);
            apps.put(new JSONObject().put("label",label).put("ms",e.getValue()));
            other-=e.getValue();count++;
        }
        return new JSONObject().put("ok",true).put("device_kind","phone").put("phone_v",1).put("device_id",id)
                .put("date",today.toString()).put("revision",store.revision()).put("monitoring",PhoneGuardService.running)
                .put("groups",groups).put("days",days).put("today",new JSONObject().put("total_ms",data.total())
                        .put("other_ms",Math.max(0,other)).put("apps",apps));
    }
}
