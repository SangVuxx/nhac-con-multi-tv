package vn.nhaccon.multitv.phone;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class MainActivity extends Activity {
    private static final int BG = Color.rgb(246,248,252), INK = Color.rgb(28,42,69),
            MUTED = Color.rgb(91,105,128), BLUE = Color.rgb(43,98,198),
            WHITE = Color.WHITE, LINE = Color.rgb(224,230,240);
    private PhoneStore store;
    private Map<String, Catalog.Item> catalog = Collections.emptyMap();
    private LinearLayout content, screen;
    private ScrollView scroll;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int tab;
    private TextView serviceStatus, lanStatus;
    private final EnumMap<Policy.Group, TextView> metrics = new EnumMap<>(Policy.Group.class);
    private final EnumMap<Policy.Group, ProgressBar> bars = new EnumMap<>(Policy.Group.class);

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = PhoneStore.get(this);
        if (saved != null) tab = Math.max(0, Math.min(2, saved.getInt("tab", 0)));
        render();
    }
    @Override protected void onResume() {
        super.onResume();
        catalog = safeScan(); store.prune(); render();
        handler.removeCallbacks(refresh); handler.postDelayed(refresh, 1000);
    }
    @Override protected void onPause() { handler.removeCallbacks(refresh); super.onPause(); }
    @Override protected void onSaveInstanceState(Bundle out) { out.putInt("tab", tab); super.onSaveInstanceState(out); }
    private Map<String, Catalog.Item> safeScan() {
        try { return Catalog.scan(this); } catch (RuntimeException ignored) { return Collections.emptyMap(); }
    }
    private final Runnable refresh = new Runnable() {
        @Override public void run() { if (tab == 0) refreshOverview(); handler.postDelayed(this, 1500); }
    };
    private void render() {
        metrics.clear(); bars.clear(); serviceStatus = null; lanStatus = null;
        screen = column(); screen.setBackgroundColor(BG);
        if (Build.VERSION.SDK_INT >= 35) {
            screen.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom); return insets;
            });
        }
        LinearLayout head = column(); head.setPadding(dp(20),dp(14),dp(20),dp(9));
        head.addView(text("Nhắc Con Phone", 25, INK, true));
        head.addView(text("Quản lý thời gian • Trên điện thoại này", 13, MUTED, false));
        screen.addView(head);

        LinearLayout tabs = new LinearLayout(this); tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(dp(12),0,dp(12),dp(8));
        String[] labels = {"Tổng quan","Ứng dụng","Thống kê"};
        for (int i=0;i<labels.length;i++) {
            int selected = i;
            Button b = button(labels[i], i == tab);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1);
            lp.setMargins(dp(3),0,dp(3),0);
            tabs.addView(b, lp);
            b.setOnClickListener(v -> { tab = selected; if (tab == 1) catalog = safeScan(); render(); });
        }
        screen.addView(tabs);
        scroll = new ScrollView(this); scroll.setFillViewport(true);
        content = column(); content.setPadding(dp(16),0,dp(16),dp(20));
        scroll.addView(content);
        screen.addView(scroll, new LinearLayout.LayoutParams(-1,0,1));
        if (tab == 0) overview();
        else if (tab == 1) applications();
        else statistics();
        setContentView(screen);
    }
    private void overview() {
        LinearLayout status = card();
        status.addView(text("Trạng thái quản lý", 17, INK, true));
        serviceStatus = text("", 15, BLUE, true); status.addView(serviceStatus);
        status.addView(text("Chỉ ghi nhận thời lượng của ứng dụng đã được xác nhận. Không đọc nội dung, tin nhắn, vị trí. Chỉ chia sẻ báo cáo khi bạn bật phiên Admin Wi-Fi.",14,MUTED,false));
        gap(status,8);
        action(status, "1. Cấp quyền truy cập sử dụng" + (Access.usage(this) ? " ✓" : ""), false,
                () -> settings(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        action(status, "2. Cho phép bảng nhắc giới hạn" + (Settings.canDrawOverlays(this) ? " ✓" : ""), false,
                () -> settings(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        action(status, "3. Bật thông báo" + (Access.notification(this) ? " ✓" : ""), false, () -> {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 31);
            else settings(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));
        });
        action(status, "Bắt đầu giới hạn", true, () -> {
            if (!Access.ready(this)) { toast("Hãy cấp đủ ba quyền trước."); return; }
            if (store.approvedCount() == 0) { toast("Xác nhận ít nhất một ứng dụng ở mục Ứng dụng."); return; }
            new AlertDialog.Builder(this).setTitle("Bật giới hạn trên thiết bị này?")
                    .setMessage("Ứng dụng sẽ đo thời gian của các app đã chọn và hiện bảng nhắc khi hết giờ. Có thông báo thường trực; bạn có thể dừng hoặc thu hồi quyền bất kỳ lúc nào. Không đọc nội dung cá nhân.")
                    .setNegativeButton("Hủy",null).setPositiveButton("Đồng ý, bật", (d,w) -> {
                        try { startForegroundService(new Intent(this, PhoneGuardService.class)); toast("Đang khởi động dịch vụ"); }
                        catch (RuntimeException denied) { toast("Android chưa cho phép khởi động dịch vụ."); }
                    }).show();
        });
        action(status, "Dừng giới hạn", false, () -> { stopService(new Intent(this, PhoneGuardService.class)); refreshOverview(); });
        addCard(status);
        LinearLayout lan=card();
        lan.addView(text("Admin qua Wi-Fi",17,INK,true));
        lanStatus=text(PhoneLan.status(),14,BLUE,true);lan.addView(lanStatus);
        lan.addView(text("Bạn quyết định ai được xem báo cáo và đổi hạn mức. Phiên hết hạn sau tối đa 60 phút.",13,MUTED,false));
        action(lan,"Ghép nối / quản lý phiên",true,()->PhoneLan.show(this));
        action(lan,"Dừng phiên Admin",false,()->{PhoneLan.stop();refreshOverview();});
        addCard(lan);
        heading("Hạn mức hôm nay");
        for (Policy.Group g : Policy.Group.values()) {
            LinearLayout c = card();
            LinearLayout header = new LinearLayout(this); header.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = text(g.label,17,INK,true); header.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            Button edit = button("Đổi",false); header.addView(edit,new LinearLayout.LayoutParams(dp(72),dp(44)));
            edit.setOnClickListener(v -> numberDialog("Hạn mức " + g.label, store.limit(g), false, minutes -> { store.setLimit(g,minutes); refreshOverview(); }));
            c.addView(header);
            TextView values = text("",16,INK,false); c.addView(values); metrics.put(g,values);
            gap(c,8);
            ProgressBar bar = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            bar.setMax(1000); bar.setProgressTintList(ColorStateList.valueOf(BLUE)); c.addView(bar,new LinearLayout.LayoutParams(-1,dp(10))); bars.put(g,bar);
            addCard(c);
        }
        content.addView(text("Hạn mức độc lập theo nhóm; có thể thêm giới hạn cho từng app. Số liệu tính xấp xỉ khi màn hình mở và app đang nổi. Không cộng lịch sử trước khi bật.",13,MUTED,false));
        refreshOverview();
    }
    private void refreshOverview() {
        if (serviceStatus != null) serviceStatus.setText(PhoneGuardService.running ? "● Đang hoạt động · " + store.approvedCount() + " app đã chọn" : "○ Chưa hoạt động");
        if(lanStatus!=null)lanStatus.setText(PhoneLan.status());
        LocalDate today=LocalDate.now();
        Ledger.Day day = store.ledger.day(today);
        for (Policy.Group g : Policy.Group.values()) {
            long used = day.group(g), quota = Policy.budgetMillis(store.effectiveLimit(today,g));
            TextView v = metrics.get(g);
            if (v != null) v.setText("Đã dùng " + format(used) + " / " + store.effectiveLimit(today,g) + " phút (gốc "+store.limit(g)+", thêm "+store.bonus(today,g)+")\nCòn " + format(Math.max(0,quota-used)));
            ProgressBar bar = bars.get(g);
            if (bar != null) bar.setProgress(quota == 0 ? 1000 : (int)Math.min(1000, used * 1000 / quota));
        }
    }
    private void applications() {
        heading("Chọn ứng dụng cần quản lý");
        content.addView(text("Tự gợi ý bằng danh mục trò chơi, mạng xã hội phổ biến và phân loại Android. Chỉ app bạn xác nhận mới được tính giờ hoặc giới hạn.",14,MUTED,false));
        action(content,"Quét lại ứng dụng",true,() -> { catalog = safeScan(); render(); });
        int suggested=0;
        for (Catalog.Item item : catalog.values()) if (item.suggestion != null && store.rule(item.pkg) == null) suggested++;
        int count = suggested;
        if (count > 0) action(content, "Duyệt tất cả " + count + " gợi ý", false, () -> {
            new AlertDialog.Builder(this).setTitle("Xác nhận phân loại tự động?")
                    .setMessage("Chọn tất cả " + count + " gợi ý hiện tại. Một số ứng dụng giao tiếp có thể cần giữ tự do; bạn có thể bỏ hoặc chỉnh từng app. Các app mới cài vẫn cần duyệt.")
                    .setNegativeButton("Hủy",null).setPositiveButton("Xác nhận", (d,w) -> {
                        boolean full = false;
                        for (Catalog.Item item:Catalog.sorted(catalog)) if (item.suggestion != null && store.rule(item.pkg) == null) {
                            if (!store.setRule(item.pkg,new Policy.Rule(item.suggestion,-1))) { full = true; break; }
                        }
                        if (full) toast("Tối đa 100 ứng dụng được quản lý.");
                        render();
                    }).show();
        });
        List<Catalog.Item> items = Catalog.sorted(catalog);
        items.sort(Comparator.comparingInt(i -> store.rule(i.pkg)!=null?0:i.suggestion!=null?1:2));
        if (items.isEmpty()) content.addView(text("Chưa thấy ứng dụng có thể quản lý. Android có thể hạn chế danh sách nhìn thấy.",14,MUTED,false));
        for (Catalog.Item item:items) {
            LinearLayout c = card();
            c.addView(text(item.label,16,INK,true));
            Policy.Rule rule = store.rule(item.pkg);
            String hint = rule != null ? "Đã chọn · " + rule.group.label + (rule.appMinutes >= 0 ? " · riêng " + rule.appMinutes + " phút/ngày" : " · theo nhóm")
                    : item.suggestion != null ? "Gợi ý · " + item.suggestion.label : "Không tự phân loại";
            c.addView(text(hint,14,rule != null ? BLUE : MUTED,false));
            if (rule == null) {
                action(c, item.suggestion != null ? "Xác nhận / đổi nhóm" : "Chọn nhóm", false, () -> editRule(item));
            } else {
                action(c,"Đổi nhóm / giới hạn riêng",false,() -> editRule(item));
                action(c,"Không quản lý app này",false,() -> { store.setRule(item.pkg,null); render(); });
            }
            addCard(c);
        }
    }
    private void editRule(Catalog.Item item) {
        Policy.Rule old = store.rule(item.pkg);
        Policy.Group initial = old != null ? old.group : item.suggestion;
        String[] labels = Arrays.stream(Policy.Group.values()).map(g->g.label).toArray(String[]::new);
        int[] choice = {initial == null ? 0 : initial.ordinal()};
        new AlertDialog.Builder(this).setTitle(item.label).setSingleChoiceItems(labels,choice[0],(d,w)->choice[0]=w)
                .setNegativeButton("Hủy",null)
                .setPositiveButton("Tiếp tục",(d,w)->numberDialog("Giới hạn riêng (−1 = theo nhóm)",old==null?-1:old.appMinutes,true,mins -> {
                    if (!safeScan().containsKey(item.pkg)) { toast("App hiện không đủ điều kiện quản lý."); return; }
                    if (!store.setRule(item.pkg,new Policy.Rule(Policy.Group.values()[choice[0]],mins))) toast("Tối đa 100 ứng dụng được quản lý.");
                    render();
                })).show();
    }
    private void statistics() {
        heading("7 ngày gần nhất");
        LocalDate today = LocalDate.now(); store.prune();
        for (int i=0;i<Ledger.DAYS;i++) {
            LocalDate day = today.minusDays(i); Ledger.Day data = store.ledger.day(day);
            LinearLayout c=card();
            c.addView(text((i==0?"Hôm nay · ":"")+day.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")),17,INK,true));
            c.addView(text(store.ledger.days.containsKey(day) ? "Tổng đã ghi nhận: "+format(data.total()) : "Chưa có dữ liệu ghi nhận",15,MUTED,false));
            for (Policy.Group g:Policy.Group.values()) c.addView(text(g.label+" · "+format(data.group(g)),14,INK,false));
            if (!data.apps().isEmpty()) {
                gap(c,8);
                List<Map.Entry<String,Long>> entries=new ArrayList<>(data.apps().entrySet());
                entries.sort(Map.Entry.<String,Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()));
                for (Map.Entry<String,Long> e: entries) {
                    Catalog.Item item=catalog.get(e.getKey());
                    c.addView(text((item!=null?item.label:e.getKey().equals("_other")?"Ứng dụng khác":e.getKey())+" · "+format(e.getValue()),13,MUTED,false));
                }
            }
            addCard(c);
        }
        action(content,"Làm mới thống kê",false,this::render);
        action(content,"Xóa thống kê các ngày trước",false,()->new AlertDialog.Builder(this).setTitle("Xóa lịch sử trước hôm nay?")
                .setMessage("Hạn mức và thời lượng hôm nay vẫn được giữ.")
                .setNegativeButton("Hủy",null).setPositiveButton("Xóa",(d,w)->{store.clearPastHistory();render();}).show());
    }

    private interface SaveNumber { void save(int value); }
    private void numberDialog(String title,int value,boolean allowMinusOne,SaveNumber save) {
        EditText entry=new EditText(this);
        entry.setInputType(InputType.TYPE_CLASS_NUMBER | (allowMinusOne?InputType.TYPE_NUMBER_FLAG_SIGNED:0));
        entry.setText(Integer.toString(value)); entry.selectAll();
        LinearLayout holder=column();holder.setPadding(dp(22),0,dp(22),0);holder.addView(entry);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(title).setView(holder)
                .setMessage(allowMinusOne?"−1 hoặc 0–1440 phút/ngày. 0 = chặn app.":"0–1440 phút/ngày. 0 = hết hạn mức.")
                .setNegativeButton("Hủy",null).setPositiveButton("Lưu",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            int n;
            try {n=Integer.parseInt(entry.getText().toString().trim());if(n<(allowMinusOne?-1:0)||n>1440)throw new NumberFormatException();}
            catch(NumberFormatException invalid){entry.setError("Nhập số phút hợp lệ");return;}
            dialog.dismiss();save.save(n);
        }));
        dialog.show();
    }
    private void settings(Intent i) { try { startActivity(i); } catch (ActivityNotFoundException e) { toast("Hãy mở mục quyền ứng dụng trong Cài đặt Android."); } }
    private void toast(String s) { Toast.makeText(this,s,Toast.LENGTH_SHORT).show(); }
    private static String format(long ms) { long sec=Math.max(0,ms/1000);return (sec/60)+"p "+(sec%60)+"s"; }
    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private GradientDrawable background(int color,int border,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(border!=0)d.setStroke(dp(1),border);return d;}
    private LinearLayout card(){LinearLayout l=column();l.setPadding(dp(16),dp(14),dp(16),dp(14));l.setBackground(background(WHITE,LINE,18));return l;}
    private void addCard(LinearLayout l){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(0,0,0,dp(12));content.addView(l,p);}
    private void heading(String s){TextView t=text(s,19,INK,true);t.setPadding(0,dp(8),0,dp(12));content.addView(t);}
    private TextView text(String s,int sp,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(sp);t.setTextColor(color);t.setLineSpacing(dp(2),1f);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    private Button button(String s,boolean primary){Button b=new Button(this);b.setAllCaps(false);b.setText(s);b.setTextSize(14);b.setTextColor(primary?WHITE:BLUE);b.setBackground(background(primary?BLUE:WHITE,primary?0:LINE,12));b.setPadding(dp(8),dp(6),dp(8),dp(6));return b;}
    private void action(LinearLayout parent,String s,boolean primary,Runnable run){Button b=button(s,primary);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(0,dp(7),0,0);b.setMinHeight(dp(46));parent.addView(b,p);b.setOnClickListener(v->run.run());}
    private void gap(LinearLayout l,int n){l.addView(new View(this),new LinearLayout.LayoutParams(1,dp(n)));}
}
