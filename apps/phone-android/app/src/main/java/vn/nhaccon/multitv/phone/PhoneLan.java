package vn.nhaccon.multitv.phone;

import android.app.*;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.*;
import android.os.*;
import android.util.Base64;
import android.view.WindowManager;
import android.widget.*;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.json.JSONObject;
import java.io.*;
import java.math.BigInteger;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;
import javax.security.auth.x500.X500Principal;

/** Explicit, visible, revocable, memory-only Wi-Fi session. No cloud or background pairing.
 * A fresh certificate and one-use invite are created for each session. */
final class PhoneLan {
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static final SecureRandom random=new SecureRandom();
    private static final int MAX_FRAME=8192;
    private static final long INVITE_MS=120_000,SESSION_MS=3_600_000;
    private static volatile Session active;
    private PhoneLan(){}
    static String status(){
        Session s=active;
        return s==null?"Chưa bật phiên Admin":s.credential==null?"Đang chờ quét QR":"Admin Wi-Fi đã ghép nối";
    }
    static boolean enabled(){return active!=null;}
    static void show(Activity activity){
        if(active!=null){
            new AlertDialog.Builder(activity).setTitle("Phiên Admin Wi-Fi")
                    .setMessage(status()+". Phiên tối đa 60 phút. Bạn có thể thu hồi quyền điều khiển ngay.")
                    .setPositiveButton("Dừng phiên",(d,w)->stop()).setNegativeButton("Đóng",null).show();return;
        }
        if(!PhoneGuardService.running||!Access.ready(activity)){
            Toast.makeText(activity,"Bắt đầu giới hạn và bật thông báo trước khi ghép nối.",Toast.LENGTH_LONG).show();return;
        }
        new AlertDialog.Builder(activity).setTitle("Cho phép Admin quản lý qua Wi-Fi?")
                .setMessage("Chỉ ghép nối với người bạn đồng ý. Admin được xem thời lượng các app đã xác nhận trong 7 ngày, đổi hạn mức nhóm và thêm giờ hôm nay. Không xem nội dung cá nhân. QR dùng một lần trong 2 phút; phiên tối đa 60 phút, có thông báo và dừng bất cứ lúc nào.")
                .setNegativeButton("Hủy",null).setPositiveButton("Đồng ý, tạo QR",(d,w)->{
                    try{
                        Session s=start(activity.getApplicationContext());
                        try{showQr(activity,s);}catch(Exception e){stop();throw e;}
                    }catch(Exception e){
                        new AlertDialog.Builder(activity).setTitle("Không mở được phiên").setMessage("Kiểm tra Wi-Fi riêng, không dùng VPN, và dịch vụ giới hạn đang hoạt động.").setPositiveButton("OK",null).show();
                    }
                }).show();
    }
    private static void showQr(Activity activity,Session s)throws Exception{
        var matrix=new QRCodeWriter().encode(s.qr(),BarcodeFormat.QR_CODE,600,600);
        int[] pixels=new int[600*600];
        for(int i=0;i<pixels.length;i++)pixels[i]=matrix.get(i%600,i/600)?Color.BLACK:Color.WHITE;
        Bitmap bitmap=Bitmap.createBitmap(pixels,600,600,Bitmap.Config.ARGB_8888);
        LinearLayout panel=new LinearLayout(activity);panel.setOrientation(LinearLayout.VERTICAL);
        TextView t=new TextView(activity);t.setText("Quét trong Nhắc Con Admin v0.4 · Cùng Wi-Fi\nMã hết hạn sau 2 phút.");t.setPadding(20,10,20,10);panel.addView(t);
        ImageView image=new ImageView(activity);image.setImageBitmap(bitmap);image.setAdjustViewBounds(true);
        panel.addView(image,new LinearLayout.LayoutParams(-1,-2));
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle("Ghép nối điện thoại").setView(panel)
                .setPositiveButton("Đóng",null).setNegativeButton("Dừng phiên",(d,w)->stop()).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        main.postDelayed(()->{if(dialog.isShowing())dialog.dismiss();},INVITE_MS);
    }
    private static String token(){byte[] b=new byte[32];random.nextBytes(b);return Base64.encodeToString(b,Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING);}
    static String digest(byte[] b)throws GeneralSecurityException{
        byte[] d=MessageDigest.getInstance("SHA-256").digest(b);StringBuilder out=new StringBuilder(64);
        for(byte x:d)out.append(String.format(Locale.ROOT,"%02x",x&255));return out.toString();
    }
    private static boolean equal(String a,String b){return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8),b.getBytes(StandardCharsets.UTF_8));}
    static boolean privateV4(InetAddress ip){
        if(!(ip instanceof Inet4Address))return false;byte[] a=ip.getAddress();int x=a[0]&255,y=a[1]&255;
        return x==10||(x==172&&y>=16&&y<=31)||(x==192&&y==168);
    }
    static boolean subnet(InetAddress a,InetAddress b,int prefix){
        if(!privateV4(a)||!privateV4(b)||prefix<1||prefix>32)return false;
        byte[] x=a.getAddress(),y=b.getAddress();
        for(int i=0;i<prefix;i++){int mask=1<<(7-i%8);if((x[i/8]&mask)!=(y[i/8]&mask))return false;}
        return true;
    }
    private static final class Link {
        final Network network;final InetAddress address; final int prefix;
        Link(Network n,InetAddress a,int p){network=n;address=a;prefix=p;}
    }
    private static Link currentLink(Context c){
        ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
        if(cm==null)return null;Network n=cm.getActiveNetwork();
        if(n==null)return null;NetworkCapabilities caps=cm.getNetworkCapabilities(n);
        if(caps==null||caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)||
                !(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)))return null;
        LinkProperties props=cm.getLinkProperties(n);if(props==null)return null;
        for(LinkAddress a:props.getLinkAddresses())if(privateV4(a.getAddress())&&a.getPrefixLength()>0&&a.getPrefixLength()<=32)
            return new Link(n,a.getAddress(),a.getPrefixLength());
        return null;
    }
    private static String identity(Context c){
        var prefs=c.getSharedPreferences("phone_lan_identity",Context.MODE_PRIVATE);
        String id=prefs.getString("id",null);if(id!=null)return id;
        id=UUID.randomUUID().toString();if(!prefs.edit().putString("id",id).commit())throw new IllegalStateException("identity");return id;
    }
    private static Session start(Context context)throws Exception{
        if(Looper.myLooper()!=Looper.getMainLooper()||active!=null||!PhoneGuardService.running||!Access.ready(context))throw new IllegalStateException("not ready");
        Link link=currentLink(context);if(link==null)throw new IllegalStateException("no private Wi-Fi");
        KeyPairGenerator gen=KeyPairGenerator.getInstance("EC");gen.initialize(new ECGenParameterSpec("secp256r1"),random);KeyPair pair=gen.generateKeyPair();
        long wall=System.currentTimeMillis();X500Principal subject=new X500Principal("CN=Nhac Con Phone LAN");
        X509Certificate cert=new JcaX509CertificateConverter().getCertificate(new JcaX509v3CertificateBuilder(subject,new BigInteger(128,random).setBit(127),
                new Date(wall-86_400_000),new Date(wall+86_400_000),subject,pair.getPublic())
                .build(new JcaContentSignerBuilder("SHA256withECDSA").build(pair.getPrivate())));
        cert.verify(pair.getPublic());char[] pass=token().toCharArray();
        KeyManagerFactory km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        try{
            KeyStore ks=KeyStore.getInstance("PKCS12");ks.load(null,null);
            ks.setKeyEntry("phone-session",pair.getPrivate(),pass,new java.security.cert.Certificate[]{cert});km.init(ks,pass);
        }finally{Arrays.fill(pass,'\0');}
        SSLContext tls=SSLContext.getInstance("TLS");tls.init(km.getKeyManagers(),null,random);
        SSLServerSocket server=(SSLServerSocket)tls.getServerSocketFactory().createServerSocket();
        try{
            server.setUseClientMode(false);server.setEnabledProtocols(new String[]{"TLSv1.2"});
            String[] ciphers=Arrays.stream(server.getSupportedCipherSuites()).filter(x->x.startsWith("TLS_ECDHE_ECDSA_WITH_AES_")&&x.contains("_GCM_")).toArray(String[]::new);
            if(ciphers.length==0)throw new IllegalStateException("cipher");
            server.setEnabledCipherSuites(ciphers);server.bind(new InetSocketAddress(link.address,0),4);server.setSoTimeout(1000);
            Session s=new Session(context,server,link,identity(context),digest(cert.getEncoded()));
            active=s;PhoneGuardService.connectionChanged(context);
            main.postDelayed(()->{if(active==s)stop();},SESSION_MS);
            main.postDelayed(()->{if(active==s&&s.credential==null)stop();},INVITE_MS);
            Thread worker=new Thread(s::loop,"phone-lan-session");worker.setDaemon(true);worker.start();
            return s;
        }catch(Exception e){server.close();if(active!=null&&active.server==server)stop();throw e;}
    }
    static void stop(){
        Session s=active;if(s==null)return;active=null;s.credential=null;
        close(s.server);close(s.client);PhoneGuardService.connectionChanged(s.context);
    }
    private static void close(Closeable s){if(s!=null)try{s.close();}catch(IOException ignored){}}
    static String beginValidation(Context c)throws Exception{return start(c.getApplicationContext()).qr();}
    private static final class Session{
        final Context context;final SSLServerSocket server;final Link link;final String id,pin,invite=token();
        final long began=SystemClock.elapsedRealtime();final RemotePolicy commands=new RemotePolicy();
        volatile String credential;volatile SSLSocket client;
        Session(Context c,SSLServerSocket server,Link link,String id,String pin){context=c;this.server=server;this.link=link;this.id=id;this.pin=pin;}
        String qr(){return "ncphone1|"+link.address.getHostAddress()+"|"+server.getLocalPort()+"|"+pin+"|"+invite+"|"+id;}
        boolean live(){return active==this&&SystemClock.elapsedRealtime()-began<SESSION_MS;}
        boolean networkCurrent(){
            Link now=currentLink(context);
            return now!=null&&now.network.equals(link.network)&&now.address.equals(link.address)&&now.prefix==link.prefix;
        }
        void loop(){
            try{
                while(live()&&networkCurrent()){
                    SSLSocket socket;
                    try{socket=(SSLSocket)server.accept();}catch(SocketTimeoutException ignored){continue;}
                    client=socket;
                    try(SSLSocket connection=socket){
                        if(!live()||!subnet(link.address,connection.getInetAddress(),link.prefix))continue;
                        connection.setUseClientMode(false);connection.setSoTimeout(5000);
                        long deadline=SystemClock.elapsedRealtime()+8000;
                        Runnable watchdog=()->close(connection);main.postDelayed(watchdog,8000);
                        try{
                            connection.startHandshake();
                            ByteArrayOutputStream buf=new ByteArrayOutputStream();InputStream in=connection.getInputStream();
                            boolean terminated=false;
                            while(buf.size()<MAX_FRAME&&SystemClock.elapsedRealtime()<deadline){
                                int ch=in.read();if(ch<0)break;if(ch==10){terminated=true;break;}buf.write(ch);
                            }
                            if(!terminated||buf.size()==0||buf.size()>=MAX_FRAME||SystemClock.elapsedRealtime()>=deadline)continue;
                            JSONObject request=new JSONObject(buf.toString("UTF-8"));
                            FutureTask<JSONObject> task=new FutureTask<>(()->dispatch(request));main.post(task);
                            JSONObject reply;
                            try{reply=task.get(5,TimeUnit.SECONDS);}catch(Exception e){task.cancel(false);throw e;}
                            byte[] bytes=(reply.toString()+"\n").getBytes(StandardCharsets.UTF_8);
                            if(bytes.length>MAX_FRAME)continue;
                            connection.getOutputStream().write(bytes);connection.getOutputStream().flush();
                        }finally{main.removeCallbacks(watchdog);}
                    }catch(Exception ignored){/* reject without exposing token or private data */}
                    finally{client=null;}
                }
            }catch(Exception ignored){}
            finally{main.post(()->{if(active==this)stop();});}
        }
        JSONObject dispatch(JSONObject request)throws Exception{
            if(!live()||!networkCurrent()||!PhoneGuardService.running||!Access.ready(context))throw new IllegalStateException("not ready");
            String op=request.getString("op"),given=request.getString("token");
            PhoneStore store=PhoneStore.get(context);
            if(op.equals("pair")){
                if(request.length()!=2||credential!=null||SystemClock.elapsedRealtime()-began>=INVITE_MS||!equal(invite,given))
                    throw new SecurityException("pair denied");
                JSONObject state=PhoneSnapshot.create(context,id,store);
                credential=token();PhoneGuardService.connectionChanged(context);return state.put("credential",credential);
            }
            String auth=credential;
            if(auth==null||!equal(auth,given))throw new SecurityException("denied");
            if(op.equals("status")&&request.length()==2)return PhoneSnapshot.create(context,id,store);
            if(op.equals("phone_command")&&request.length()==3){
                JSONObject cmd=request.getJSONObject("command");
                if(cmd.length()!=6)throw new IllegalArgumentException("fields");
                String rawId=cmd.getString("command_id");UUID uuid=UUID.fromString(rawId);
                if(!uuid.toString().equals(rawId))throw new IllegalArgumentException("uuid");
                long rev=integer(cmd.get("expected_revision")),mins=integer(cmd.get("minutes"));
                if(mins<0||mins>1440)throw new IllegalArgumentException("minutes");
                RemotePolicy.Command command=new RemotePolicy.Command(uuid,RemotePolicy.Kind.valueOf(cmd.getString("type")),
                        Policy.Group.valueOf(cmd.getString("group")),(int)mins,rev,LocalDate.parse(cmd.getString("date")));
                RemotePolicy.Receipt receipt=commands.execute(command,store,LocalDate.now());
                return PhoneSnapshot.create(context,id,store).put("command_id",rawId)
                        .put("outcome",receipt.outcome.name()).put("receipt_reason",receipt.reason);
            }
            throw new IllegalArgumentException("op");
        }
        private long integer(Object value){
            if(!(value instanceof Integer)&&!(value instanceof Long))throw new IllegalArgumentException("integer");
            return ((Number)value).longValue();
        }
    }
}
