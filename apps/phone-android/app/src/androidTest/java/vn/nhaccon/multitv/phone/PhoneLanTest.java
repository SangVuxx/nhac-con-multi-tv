package vn.nhaccon.multitv.phone;

import android.app.*;
import android.content.*;
import android.os.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.cert.*;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class PhoneLanTest {
    private final Instrumentation inst=InstrumentationRegistry.getInstrumentation();
    private final Context context=inst.getTargetContext();
    private void shell(String command)throws Exception{
        try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(inst.getUiAutomation().executeShellCommand(command))){
            byte[] b=new byte[1024];while(in.read(b)!=-1){}
        }
    }
    private static SSLContext pinned(String pin)throws Exception {
        X509TrustManager trust=new X509TrustManager(){
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            public void checkClientTrusted(X509Certificate[] c,String a)throws CertificateException{throw new CertificateException("server only");}
            public void checkServerTrusted(X509Certificate[] c,String a)throws CertificateException{
                try{if(c==null||c.length==0||!PhoneLan.digest(c[0].getEncoded()).equals(pin))throw new CertificateException("pin");}
                catch(Exception e){throw new CertificateException("pin",e);}
            }
        };
        SSLContext tls=SSLContext.getInstance("TLSv1.2");tls.init(null,new TrustManager[]{trust},null);return tls;
    }
    private static JSONObject request(SSLContext tls,String[] qr,String op,String token,JSONObject cmd)throws Exception{
        try(SSLSocket socket=(SSLSocket)tls.getSocketFactory().createSocket(qr[1],Integer.parseInt(qr[2]))){
            socket.setEnabledProtocols(new String[]{"TLSv1.2"});socket.setSoTimeout(8000);socket.startHandshake();
            JSONObject req=new JSONObject().put("op",op).put("token",token);if(cmd!=null)req.put("command",cmd);
            socket.getOutputStream().write((req.toString()+"\n").getBytes(StandardCharsets.UTF_8));socket.getOutputStream().flush();
            String line=new BufferedReader(new InputStreamReader(socket.getInputStream(),StandardCharsets.UTF_8)).readLine();
            return line==null?null:new JSONObject(line);
        }
    }
    private static JSONObject denied(SSLContext tls,String[] qr,String op,String token,JSONObject cmd)throws Exception{
        try{return request(tls,qr,op,token,cmd);}catch(IOException e){return null;}
    }
    private static JSONObject command(JSONObject state,String type,int minutes)throws JSONException{
        return new JSONObject().put("command_id",UUID.randomUUID().toString()).put("type",type)
                .put("group","SOCIAL").put("minutes",minutes).put("expected_revision",state.getLong("revision"))
                .put("date",state.getString("date"));
    }
    private static JSONObject group(JSONObject state,String name)throws JSONException{
        JSONArray a=state.getJSONArray("groups");for(int i=0;i<a.length();i++)if(a.getJSONObject(i).getString("group").equals(name))return a.getJSONObject(i);
        throw new AssertionError("missing group");
    }
    @Test public void authenticatedPinnedPairSetGrantReplayAndRevoke()throws Exception{
        String pkg=context.getPackageName();Activity activity=null;
        try{
            shell("input keyevent KEYCODE_WAKEUP");shell("wm dismiss-keyguard");
            shell("appops set "+pkg+" GET_USAGE_STATS allow");shell("appops set "+pkg+" SYSTEM_ALERT_WINDOW allow");
            assertTrue(Access.ready(context));
            activity=inst.startActivitySync(new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            inst.runOnMainSync(()->{
                PhoneStore store=PhoneStore.get(context);store.setLimit(Policy.Group.SOCIAL,45);
                context.startForegroundService(new Intent(context,PhoneGuardService.class));
            });
            long until=SystemClock.elapsedRealtime()+10000;
            while(!PhoneGuardService.running&&SystemClock.elapsedRealtime()<until)SystemClock.sleep(100);
            assertTrue(PhoneGuardService.running);
            AtomicReference<String> raw=new AtomicReference<>();
            AtomicReference<Exception> error=new AtomicReference<>();
            inst.runOnMainSync(()->{try{raw.set(PhoneLan.beginValidation(context));}catch(Exception e){error.set(e);}});
            if(error.get()!=null)throw error.get();String[] qr=raw.get().split("\\|");
            assertEquals("ncphone1",qr[0]);assertEquals(6,qr.length);
            SSLContext tls=pinned(qr[3]);
            assertNull(denied(pinned("0000000000000000000000000000000000000000000000000000000000000000"),qr,"pair",qr[4],null));
            assertNull(denied(tls,qr,"status",qr[4],null));
            JSONObject pair=request(tls,qr,"pair",qr[4],null);assertNotNull(pair);
            String credential=pair.getString("credential");assertNotEquals(qr[4],credential);
            assertNull(denied(tls,qr,"pair",qr[4],null));
            assertEquals(qr[5],pair.getString("device_id"));assertEquals("phone",pair.getString("device_kind"));
            assertEquals(7,pair.getJSONArray("days").length());
            assertNull(denied(tls,qr,"status","incorrect",null));
            // Fixture data through the real Store. No unapproved app inventory is included.
            long before=pair.getJSONObject("today").getLong("total_ms");
            inst.runOnMainSync(()->PhoneStore.get(context).record(LocalDate.now(),"fixture.report",new Policy.Rule(Policy.Group.SOCIAL,-1),2000));
            JSONObject current=request(tls,qr,"status",credential,null);
            assertEquals(before+2000,current.getJSONObject("today").getLong("total_ms"));
            JSONObject set=command(current,"SET_LIMIT",25);
            assertNull(denied(tls,qr,"phone_command","incorrect",set));
            JSONObject applied=request(tls,qr,"phone_command",credential,set);assertEquals("APPLIED",applied.getString("outcome"));
            assertEquals(25,group(applied,"SOCIAL").getInt("base_min"));
            int originalBonus=group(applied,"SOCIAL").getInt("bonus_min");
            JSONObject grant=command(applied,"GRANT_MINUTES",15);
            JSONObject granted=request(tls,qr,"phone_command",credential,grant);assertEquals("APPLIED",granted.getString("outcome"));
            assertEquals(originalBonus+15,group(granted,"SOCIAL").getInt("bonus_min"));
            JSONObject replay=request(tls,qr,"phone_command",credential,grant);
            assertEquals(originalBonus+15,group(replay,"SOCIAL").getInt("bonus_min"));
            assertNull(denied(tls,qr,"phone_command",credential,new JSONObject(grant.toString()).put("minutes",30)));
            JSONObject stale=command(applied,"SET_LIMIT",90);
            JSONObject conflict=request(tls,qr,"phone_command",credential,stale);assertEquals("CONFLICT",conflict.getString("outcome"));
            assertEquals(25,group(conflict,"SOCIAL").getInt("base_min"));
            assertEquals(before+2000,conflict.getJSONObject("today").getLong("total_ms"));
            inst.runOnMainSync(PhoneLan::stop);
            assertNull(denied(tls,qr,"status",credential,null));
        }finally{
            inst.runOnMainSync(()->{
                PhoneLan.stop();context.stopService(new Intent(context,PhoneGuardService.class));
                PhoneStore.get(context).setLimit(Policy.Group.SOCIAL,45);
            });
            if(activity!=null){Activity a=activity;inst.runOnMainSync(a::finish);}
            shell("appops set "+pkg+" GET_USAGE_STATS default");shell("appops set "+pkg+" SYSTEM_ALERT_WINDOW default");
        }
    }
}
