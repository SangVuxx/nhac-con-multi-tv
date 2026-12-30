package vn.nhaccon.multitv.phone;

import android.content.Context;
import android.content.Intent;
import android.app.Activity;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.*;
import org.junit.runner.RunWith;
import java.time.LocalDate;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class PhoneStoreTest {
    private Context context;
    @Before public void clean() {
        context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.getSharedPreferences("local_usage_v1",Context.MODE_PRIVATE).edit().clear().commit();
    }
    @After public void clear() { context.getSharedPreferences("local_usage_v1",Context.MODE_PRIVATE).edit().clear().commit(); }
    @Test public void reloadPreservesLimitsRulesAndHistory() {
        PhoneStore first=new PhoneStore(context);
        LocalDate day=LocalDate.now();
        Policy.Rule game=new Policy.Rule(Policy.Group.GAME,2);
        first.setLimit(Policy.Group.GAME,1);
        assertTrue(first.setRule("fixture.a",game));
        first.record(day,"fixture.a",game,2000);
        first.record(day.minusDays(1),"fixture.a",game,1000);
        PhoneStore restored=new PhoneStore(context);
        assertEquals(1,restored.limit(Policy.Group.GAME));
        assertEquals(2,restored.rule("fixture.a").appMinutes);
        assertEquals(2000,restored.ledger.day(day).app("fixture.a"));
        assertEquals(58000,restored.remaining(day,"fixture.a",restored.rule("fixture.a")));
        restored.clearPastHistory();
        PhoneStore afterDelete=new PhoneStore(context);
        assertEquals(2000,afterDelete.ledger.day(day).total());
        assertEquals(0,afterDelete.ledger.day(day.minusDays(1)).total());
    }
    @Test public void catalogExcludesTheManagerAndSystemSettings() {
        assertFalse(Catalog.scan(context).containsKey(context.getPackageName()));
        assertFalse(Catalog.scan(context).containsKey("com.android.settings"));
    }
    @Test public void activityStartsWithoutPermissionOrNetwork() {
        Activity activity=InstrumentationRegistry.getInstrumentation().startActivitySync(
                new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertNotNull(activity.findViewById(android.R.id.content));
        assertFalse(PhoneGuardService.running);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(activity::finish);
    }
}
