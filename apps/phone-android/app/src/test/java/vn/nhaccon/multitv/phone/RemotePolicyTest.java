package vn.nhaccon.multitv.phone;
import org.junit.Test;
import static org.junit.Assert.*;
import java.time.LocalDate;
import java.util.*;

public class RemotePolicyTest {
    private final LocalDate day=LocalDate.of(2026,12,30);
    private static final Policy.Group GAME=Policy.Group.GAME;
    private static final class Model implements RemotePolicy.State {
        long rev;int base=60,bonus;LocalDate date;
        public long revision(){return rev;}
        public int limit(Policy.Group g){return base;}
        public int bonus(LocalDate d,Policy.Group g){return d.equals(date)?bonus:0;}
        public void setLimit(Policy.Group g,int minutes){base=minutes;rev++;}
        public boolean grant(LocalDate d,Policy.Group g,int minutes){
            if(base+bonus(d,g)+minutes>1440)return false;
            bonus=bonus(d,g)+minutes;date=d;rev++;return true;
        }
    }
    private RemotePolicy.Command cmd(RemotePolicy.Kind kind,int minutes,long rev,LocalDate date){
        return new RemotePolicy.Command(UUID.randomUUID(),kind,GAME,minutes,rev,date);
    }
    @Test public void baseChangeAndTodayGrantAreIndependent() {
        Model m=new Model();RemotePolicy p=new RemotePolicy();
        assertEquals(RemotePolicy.Outcome.APPLIED,p.execute(cmd(RemotePolicy.Kind.SET_LIMIT,40,0,day),m,day).outcome);
        assertEquals(RemotePolicy.Outcome.APPLIED,p.execute(cmd(RemotePolicy.Kind.GRANT_MINUTES,15,1,day),m,day).outcome);
        assertEquals(40,m.base);assertEquals(15,m.bonus(day,GAME));assertEquals(0,m.bonus(day.plusDays(1),GAME));
    }
    @Test public void duplicateGrantHasSameReceiptAndNoDoubleApply() {
        Model m=new Model();RemotePolicy p=new RemotePolicy();
        var c=cmd(RemotePolicy.Kind.GRANT_MINUTES,15,0,day);
        var first=p.execute(c,m,day);assertSame(first,p.execute(c,m,day));assertEquals(15,m.bonus);
    }
    @Test(expected=IllegalArgumentException.class) public void reusedIdWithDifferentPayloadDenied() {
        Model m=new Model();RemotePolicy p=new RemotePolicy();
        var c=cmd(RemotePolicy.Kind.GRANT_MINUTES,15,0,day);p.execute(c,m,day);
        p.execute(new RemotePolicy.Command(c.id,c.kind,c.group,30,c.revision,c.day),m,day);
    }
    @Test public void staleRevisionAndWrongDayCannotMutate() {
        Model m=new Model();RemotePolicy p=new RemotePolicy();
        assertEquals(RemotePolicy.Outcome.CONFLICT,p.execute(cmd(RemotePolicy.Kind.SET_LIMIT,10,1,day),m,day).outcome);
        assertEquals(RemotePolicy.Outcome.CONFLICT,p.execute(cmd(RemotePolicy.Kind.GRANT_MINUTES,15,0,day.minusDays(1)),m,day).outcome);
        assertEquals(60,m.base);assertEquals(0,m.bonus);
    }
    @Test public void dailyCapAndBoundedReplayTable() {
        Model m=new Model();RemotePolicy p=new RemotePolicy();m.base=1435;
        var rejected=p.execute(cmd(RemotePolicy.Kind.GRANT_MINUTES,15,0,day),m,day);
        assertEquals("DAILY_CAP",rejected.reason);assertEquals(0,m.bonus);
        for(int i=1;i<RemotePolicy.MAX_COMMANDS;i++)p.execute(cmd(RemotePolicy.Kind.SET_LIMIT,20,m.rev,day),m,day);
        assertEquals("SESSION_LIMIT",p.execute(cmd(RemotePolicy.Kind.SET_LIMIT,100,m.rev,day),m,day).reason);
        assertEquals(20,m.base);
    }
    @Test(expected=IllegalArgumentException.class) public void grantCannotBeNegative() {
        cmd(RemotePolicy.Kind.GRANT_MINUTES,-15,0,day);
    }
}
