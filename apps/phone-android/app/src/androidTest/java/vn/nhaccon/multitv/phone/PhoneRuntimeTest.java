package vn.nhaccon.multitv.phone;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.*;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class PhoneRuntimeTest {
    private static final String FIXTURE = "vn.nhaccon.fixture.game";
    private final Instrumentation inst=InstrumentationRegistry.getInstrumentation();
    private final Context context=inst.getTargetContext();
    private void shell(String command) throws Exception {
        try (ParcelFileDescriptor p=inst.getUiAutomation().executeShellCommand(command);
             InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(p)) {
            byte[] buf=new byte[1024]; while(in.read(buf)!=-1) { }
        }
    }
    private boolean main(BooleanSupplier test) {
        AtomicBoolean value=new AtomicBoolean();
        inst.runOnMainSync(()->value.set(test.getAsBoolean()));
        return value.get();
    }
    private void waitFor(String message,BooleanSupplier test,long timeout) {
        long end=SystemClock.elapsedRealtime()+timeout;
        while(SystemClock.elapsedRealtime()<end) {
            if(main(test)) return;
            SystemClock.sleep(350);
        }
        assertTrue(message,main(test));
    }
    @Test public void realForegroundFixtureIsClassifiedMeasuredAndLimitNoticeAppears() throws Exception {
        String pkg=context.getPackageName();
        Activity activity=null;
        try {
            shell("input keyevent KEYCODE_WAKEUP"); shell("wm dismiss-keyguard");
            shell("appops set "+pkg+" GET_USAGE_STATS allow");
            shell("appops set "+pkg+" SYSTEM_ALERT_WINDOW allow");
            assertTrue("emulator Usage Access and overlay must be granted",Access.ready(context));
            Catalog.Item item=Catalog.scan(context).get(FIXTURE);
            assertNotNull("fixture APK must be installed by emulator job",item);
            assertEquals(Policy.Group.GAME,item.suggestion);
            activity=inst.startActivitySync(new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            inst.runOnMainSync(()->{
                PhoneStore s=PhoneStore.get(context);
                s.setLimit(Policy.Group.GAME,60);
                s.setRule(FIXTURE,new Policy.Rule(Policy.Group.GAME,-1));
                context.startForegroundService(new Intent(context,PhoneGuardService.class));
            });
            waitFor("visible service did not start",()->PhoneGuardService.running,10000);
            shell("am start -W -n "+FIXTURE+"/vn.nhaccon.fixture.FixtureActivity");
            waitFor("foreground fixture not measured",()->PhoneStore.get(context).ledger.day(LocalDate.now()).app(FIXTURE)>=1000,25000);
            inst.runOnMainSync(()->PhoneStore.get(context).setLimit(Policy.Group.GAME,0));
            waitFor("the limit overlay was not added",()->FIXTURE.equals(PhoneGuardService.noticePackage),20000);
            shell("input keyevent KEYCODE_HOME");
            waitFor("overlay should disappear outside the managed app",()->PhoneGuardService.noticePackage==null,20000);
            inst.runOnMainSync(()->context.stopService(new Intent(context,PhoneGuardService.class)));
            waitFor("monitor did not stop",()->!PhoneGuardService.running,10000);
        } finally {
            inst.runOnMainSync(()->{
                context.stopService(new Intent(context,PhoneGuardService.class));
                PhoneStore s=PhoneStore.get(context);
                s.setRule(FIXTURE,null);
                s.setLimit(Policy.Group.GAME,Policy.Group.GAME.defaultMinutes);
            });
            if(activity!=null) { Activity a=activity; inst.runOnMainSync(a::finish); }
            shell("appops set "+pkg+" GET_USAGE_STATS default");
            shell("appops set "+pkg+" SYSTEM_ALERT_WINDOW default");
        }
    }
}
