package vn.nhaccon.multitv.phone;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.time.LocalDate;
import java.util.*;

/** Used on the main thread by the Activity and the local service, in the same process.
 * Data stays local except explicit LAN report snapshots. No content or location. */
final class PhoneStore implements RemotePolicy.State {
    private static PhoneStore instance;
    static PhoneStore get(Context c) {
        if (instance == null) instance = new PhoneStore(c.getApplicationContext());
        return instance;
    }
    private final SharedPreferences prefs;
    private final EnumMap<Policy.Group, Integer> limits = new EnumMap<>(Policy.Group.class);
    private final Map<String, Policy.Rule> rules = new HashMap<>();
    final Ledger ledger = new Ledger();
    private long revision;
    private LocalDate bonusDay;
    private final EnumMap<Policy.Group,Integer> bonuses = new EnumMap<>(Policy.Group.class);
    PhoneStore(Context c) {
        prefs = c.getSharedPreferences("local_usage_v1", Context.MODE_PRIVATE);
        revision = Math.max(0, prefs.getLong("policy_revision",0));
        try { bonusDay = LocalDate.parse(prefs.getString("bonus_day","")); }
        catch (java.time.DateTimeException ignored) { bonusDay = null; }
        for (Policy.Group group : Policy.Group.values()) {
            limits.put(group, Math.max(0, Math.min(1440, prefs.getInt("limit." + group.name(), group.defaultMinutes))));
            bonuses.put(group, Math.max(0, Math.min(1440, prefs.getInt("bonus."+group.name(),0))));
        }
        try {
            JSONObject all = new JSONObject(prefs.getString("rules", "{}"));
            Iterator<String> it = all.keys();
            while (it.hasNext()) {
                String pkg = it.next();
                if (rules.size() >= 100) break;
                JSONObject obj = all.getJSONObject(pkg);
                try {
                    rules.put(pkg, new Policy.Rule(Policy.Group.valueOf(obj.getString("group")), obj.getInt("appMinutes")));
                } catch (IllegalArgumentException ignored) { /* unknown rule */ }
            }
        } catch (JSONException ignored) { /* invalid local data is not permission to block */ }
        try {
            JSONObject days = new JSONObject(prefs.getString("usage", "{}"));
            Iterator<String> it = days.keys();
            while (it.hasNext()) {
                String date = it.next();
                try {
                    LocalDate parsed = LocalDate.parse(date);
                    JSONObject day = days.getJSONObject(date);
                    Ledger.Day d = new Ledger.Day();
                    JSONObject gs = day.getJSONObject("groups"), as = day.getJSONObject("apps");
                    long total = 0;
                    for (Policy.Group g : Policy.Group.values()) {
                        long value = Math.min(Ledger.MAX_DAY_MS - total, Math.max(0, gs.optLong(g.name(), 0)));
                        d.groups.put(g, value);
                        total += value;
                    }
                    long appTotal = 0;
                    Iterator<String> pkgs = as.keys();
                    while (pkgs.hasNext() && d.apps.size() <= Ledger.MAX_APPS) {
                        String pkg = pkgs.next();
                        long value = Math.min(total - appTotal, Math.max(0, as.optLong(pkg, 0)));
                        if (value > 0) d.apps.put(pkg, value);
                        appTotal += value;
                    }
                    if (appTotal < total) d.apps.put("_other", d.app("_other") + total - appTotal);
                    ledger.days.put(parsed, d);
                } catch (IllegalArgumentException | java.time.DateTimeException | JSONException ignored) { }
            }
        } catch (JSONException ignored) { }
        prune();
    }
    @Override public long revision() { return revision; }
    @Override public int limit(Policy.Group g) { return limits.get(g); }
    @Override public int bonus(LocalDate date, Policy.Group g) {
        return date.equals(bonusDay) ? bonuses.getOrDefault(g,0) : 0;
    }
    int effectiveLimit(LocalDate day, Policy.Group g) { return Math.min(1440,limit(g)+bonus(day,g)); }
    private long nextRevision() { return Math.addExact(revision,1); }
    @Override public void setLimit(Policy.Group g, int mins) {
        Policy.budgetMillis(mins);
        if(limit(g)==mins) return;
        long next=nextRevision();
        if(!prefs.edit().putInt("limit."+g.name(),mins).putLong("policy_revision",next).commit())
            throw new IllegalStateException("policy write failed");
        limits.put(g,mins);revision=next;
    }
    /** Today's bonus is independent of the recurring base limit, and is never carried to a new day. */
    @Override public boolean grant(LocalDate day, Policy.Group g, int minutes) {
        if(!LocalDate.now().equals(day)||minutes<1||minutes>120||effectiveLimit(day,g)+minutes>1440) return false;
        long next=nextRevision();
        EnumMap<Policy.Group,Integer> updated=new EnumMap<>(Policy.Group.class);
        SharedPreferences.Editor edit=prefs.edit().putString("bonus_day",day.toString()).putLong("policy_revision",next);
        for(Policy.Group k:Policy.Group.values()) {
            int value=bonus(day,k)+(k==g?minutes:0);
            updated.put(k,value);edit.putInt("bonus."+k.name(),value);
        }
        if(!edit.commit()) throw new IllegalStateException("bonus write failed");
        bonuses.clear();bonuses.putAll(updated);bonusDay=day;revision=next;
        return true;
    }
    Policy.Rule rule(String pkg) { return rules.get(pkg); }
    boolean setRule(String pkg, Policy.Rule rule) {
        Policy.Rule old=rules.get(pkg);
        if (rule==null&&old==null) return true;
        if (old!=null&&rule!=null&&old.group==rule.group&&old.appMinutes==rule.appMinutes) return true;
        Map<String,Policy.Rule> updated=new HashMap<>(rules);
        if(rule==null)updated.remove(pkg);
        else {
            if (!updated.containsKey(pkg)&&updated.size()>=100)return false;
            updated.put(pkg,rule);
        }
        JSONObject all=new JSONObject();
        try {
            for(Map.Entry<String,Policy.Rule> e:updated.entrySet()) {
                JSONObject r=new JSONObject();
                r.put("group",e.getValue().group.name());r.put("appMinutes",e.getValue().appMinutes);all.put(e.getKey(),r);
            }
            long next=nextRevision();
            if(!prefs.edit().putString("rules",all.toString()).putLong("policy_revision",next).commit())
                throw new IllegalStateException("rule write failed");
            rules.clear();rules.putAll(updated);revision=next;
        } catch(JSONException impossible) {throw new IllegalStateException(impossible);}
        return true;
    }
    int approvedCount() { return rules.size(); }
    long remaining(LocalDate date, String pkg, Policy.Rule rule) {
        Ledger.Day day = ledger.day(date);
        long appUse = day.app(pkg);
        // If a highly unusual number of distinct apps has filled the report,
        // use the overflow bucket conservatively for an unlisted per-app cap.
        if (!day.apps.containsKey(pkg) && day.apps.size() >= Ledger.MAX_APPS) appUse = day.app("_other");
        return Policy.remaining(rule, rule == null ? 0 : effectiveLimit(date,rule.group), rule == null ? 0 : day.group(rule.group), appUse);
    }
    void record(LocalDate day, String pkg, Policy.Rule rule, long elapsed) {
        if (elapsed <= 0) return;
        ledger.record(day, pkg, rule, elapsed);
        persist();
    }
    void prune() {
        int n = ledger.days.size();
        ledger.prune(LocalDate.now());
        if (n != ledger.days.size()) persist();
    }
    void clearPastHistory() { ledger.days.keySet().removeIf(d -> !d.equals(LocalDate.now())); persist(); }
    private void persist() {
        JSONObject all = new JSONObject();
        try {
            for (Map.Entry<LocalDate, Ledger.Day> e : ledger.days.entrySet()) {
                JSONObject day = new JSONObject(), gs = new JSONObject(), as = new JSONObject();
                for (Policy.Group g : Policy.Group.values()) gs.put(g.name(), e.getValue().group(g));
                for (Map.Entry<String, Long> a : e.getValue().apps.entrySet()) as.put(a.getKey(), a.getValue());
                day.put("groups", gs);
                day.put("apps", as);
                all.put(e.getKey().toString(), day);
            }
            prefs.edit().putString("usage", all.toString()).apply();
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }
}
