package vn.nhaccon.multitv.phone;
import org.junit.Test;
import static org.junit.Assert.*;
import java.time.LocalDate;

public class PolicyTest {
    private static final Policy.Rule GAME = new Policy.Rule(Policy.Group.GAME,-1);
    private static final Policy.Rule SOCIAL = new Policy.Rule(Policy.Group.SOCIAL,-1);
    private static final LocalDate TODAY = LocalDate.of(2026,12,30);
    @Test public void knownGamesWorkEvenWhenAndroidDoesNotDeclareCategory() {
        assertEquals(Policy.Group.GAME,Policy.suggest("com.garena.game.kgvn",-1,true));
        assertEquals(Policy.Group.GAME,Policy.suggest("com.dts.freefireth",4,true));
        assertEquals(Policy.Group.GAME,Policy.suggest("com.roblox.client",-1,true));
    }
    @Test public void vietnamSocialAndVideoCatalog() {
        assertEquals(Policy.Group.SOCIAL,Policy.suggest("com.zing.zalo",-1,true));
        assertEquals(Policy.Group.SOCIAL,Policy.suggest("com.facebook.katana",-1,true));
        assertEquals(Policy.Group.SOCIAL,Policy.suggest("com.ss.android.ugc.trill",-1,true));
        assertEquals(Policy.Group.VIDEO,Policy.suggest("com.google.android.youtube",-1,true));
    }
    @Test public void unknownCategoryAndProtectedAreConservative() {
        assertNull(Policy.suggest("com.dts.freefireth",-1,false));
        assertNull(Policy.suggest("unknown.app",-1,true));
        assertNull(Policy.suggest("ordinary.tools",7,true));
        assertEquals(Policy.Group.GAME,Policy.suggest("new.game",0,true));
        assertEquals(Policy.Group.SOCIAL,Policy.suggest("new.social",4,true));
    }
    @Test public void groupsHaveIndependentSharedCounters() {
        Ledger l=new Ledger();
        l.record(TODAY,"game.a",GAME,2000);
        l.record(TODAY,"game.b",GAME,3000);
        l.record(TODAY,"social.a",SOCIAL,1000);
        assertEquals(5000,l.day(TODAY).group(Policy.Group.GAME));
        assertEquals(1000,l.day(TODAY).group(Policy.Group.SOCIAL));
        assertEquals(6000,l.day(TODAY).total());
        assertEquals(55000,Policy.remaining(GAME,1,l.day(TODAY).group(Policy.Group.GAME),0));
        assertEquals(59000,Policy.remaining(SOCIAL,1,l.day(TODAY).group(Policy.Group.SOCIAL),1000));
    }
    @Test public void individualLimitCannotExtendGroupLimit() {
        Policy.Rule rule = new Policy.Rule(Policy.Group.GAME,10);
        assertEquals(30_000,Policy.remaining(rule,60,0,570000));
        assertEquals(10_000,Policy.remaining(rule,1,50000,0));
        assertEquals(0,Policy.remaining(rule,0,0,0));
        assertEquals(0,Policy.remaining(new Policy.Rule(Policy.Group.GAME,0),60,0,0));
    }
    @Test public void unapprovedNeverCountedOrBlocked() {
        Ledger l=new Ledger();
        l.record(TODAY,"unknown",null,2000);
        assertEquals(0,l.day(TODAY).total());
        assertEquals(Long.MAX_VALUE,Policy.remaining(null,0,0,0));
    }
    @Test public void localDayRolloverDoesNotResetHistory() {
        Ledger l=new Ledger();
        l.record(TODAY,"game",GAME,2000);
        l.record(TODAY.plusDays(1),"game",GAME,3000);
        assertEquals(2000,l.day(TODAY).app("game"));
        assertEquals(3000,l.day(TODAY.plusDays(1)).app("game"));
        assertEquals(0,l.day(TODAY.plusDays(2)).app("game"));
    }
    @Test public void sevenDaysOnlyAndOverflowPreservesTotals() {
        Ledger l=new Ledger();
        for(int i=0;i<10;i++)l.record(TODAY.plusDays(i),"game",GAME,2000);
        assertEquals(7,l.days.size());
        assertEquals(0,l.day(TODAY).total());
        for(int i=0;i<200;i++)l.record(TODAY.plusDays(10),"app"+i,GAME,1000);
        assertEquals(200000,l.day(TODAY.plusDays(10)).total());
        assertEquals(50000,l.day(TODAY.plusDays(10)).app("_other"));
        assertTrue(l.day(TODAY.plusDays(10)).apps().size()<=151);
    }
    @Test public void screenOffSwitchGapAndMidnightNeverCharged() {
        assertEquals(2000,Ledger.tick("a","a",TODAY,TODAY,true,true,2000));
        assertEquals(0,Ledger.tick("a","b",TODAY,TODAY,true,true,2000));
        assertEquals(0,Ledger.tick("a","a",TODAY,TODAY,true,false,2000));
        assertEquals(0,Ledger.tick("a","a",TODAY,TODAY,false,true,2000));
        assertEquals(0,Ledger.tick("a","a",TODAY,TODAY.plusDays(1),true,true,2000));
        assertEquals(0,Ledger.tick("a","a",TODAY,TODAY,true,true,5000));
        assertEquals(0,Ledger.tick(null,"a",TODAY,TODAY,true,true,2000));
    }
    @Test public void changingLimitsDoesNotRewriteUsage() {
        Ledger l=new Ledger();
        l.record(TODAY,"game",GAME,2000);
        assertEquals(0,Policy.remaining(GAME,0,l.day(TODAY).group(Policy.Group.GAME),2000));
        assertEquals(58000,Policy.remaining(GAME,1,l.day(TODAY).group(Policy.Group.GAME),2000));
        assertEquals(2000,l.day(TODAY).app("game"));
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsBadLimit() {
        new Policy.Rule(Policy.Group.GAME,1441);
    }
}
