import vn.nhaccon.multitv.tv.control.DailyCommand;
import vn.nhaccon.multitv.tv.control.DailyCommandProcessor;
import vn.nhaccon.multitv.tv.control.DailyState;
import java.util.*;

public class DailyCommandTest {
    static final String A="f13696c1-8173-491f-bfbd-e17bc2185249";
    static final String B="71acda83-00cf-4772-a927-138be5413c65";
    static final String DAY="2026-12-30", TOMORROW="2026-12-31";
    static final long NOW=1798600000L;
    static int passed=0;

    static final class MemoryStore implements DailyCommandProcessor.Store {
        final Set<String> actors=new HashSet<>(Arrays.asList("parent-a"));
        Map<String, DailyCommandProcessor.StoredReceipt> receipts=new HashMap<>();
        DailyState state=new DailyState(DAY,90,0,100000,false,false,100,200,300);
        boolean failReceipt=false;
        @Override public synchronized <T> T transaction(DailyCommandProcessor.Work<T> work) {
            final DailyState[] pending={state};
            Map<String, DailyCommandProcessor.StoredReceipt> journal=new HashMap<>(receipts);
            T out=work.execute(new DailyCommandProcessor.Transaction() {
                public boolean authorized(String actor) { return actors.contains(actor); }
                public long policyRevision() { return 2; }
                public DailyCommandProcessor.StoredReceipt findReceipt(String id) { return journal.get(id); }
                public DailyState loadDay(String day) { return pending[0]; }
                public void saveDay(DailyState value) { pending[0]=value; }
                public void insertReceipt(String id, DailyCommandProcessor.StoredReceipt value) {
                    if (failReceipt) throw new IllegalStateException("simulate failed write");
                    if (journal.putIfAbsent(id,value)!=null) throw new IllegalStateException("duplicate receipt");
                }
            });
            state=pending[0]; receipts=journal; return out;
        }
    }

    static DailyCommand cmd(DailyCommand.Type type, Integer minutes, Boolean enabled) {
        return new DailyCommand(A,UUID.randomUUID().toString(),NOW,NOW+60,DAY,type,minutes,enabled);
    }
    static DailyCommandProcessor gate(MemoryStore s) { return new DailyCommandProcessor(A,s); }
    static DailyCommandProcessor.Receipt run(MemoryStore s, DailyCommand c) { return gate(s).execute(c,"parent-a",NOW,DAY); }
    static void equal(Object a,Object b) {
        if (!Objects.equals(a,b)) throw new AssertionError(a+" != "+b);
    }
    static void test(String name,Runnable f) { f.run(); passed++; System.out.println("PASS "+name); }
    static void fail(Class<? extends Throwable> kind, Runnable f) {
        try {f.run();} catch (Throwable t) {if(kind.isInstance(t)) return; throw new AssertionError(t);}
        throw new AssertionError("Expected "+kind);
    }

    public static void main(String[] args) {
        test("grant exactly once across retry", () -> {
            MemoryStore s=new MemoryStore(); DailyCommand c=cmd(DailyCommand.Type.GRANT_MINUTES,15,null);
            equal(run(s,c).outcome,DailyCommandProcessor.Outcome.APPLIED);
            equal(run(s,c).reason,DailyCommandProcessor.Reason.OK);equal(s.state.bonusMinutes,15);equal(s.receipts.size(),1);
        });
        test("same ID modified payload rejected", () -> {
            MemoryStore s=new MemoryStore(); DailyCommand c=cmd(DailyCommand.Type.GRANT_MINUTES,15,null);run(s,c);
            DailyCommand forged=new DailyCommand(A,c.commandId,NOW,NOW+60,DAY,c.type,60,null);
            equal(run(s,forged).reason,DailyCommandProcessor.Reason.ID_REUSED);equal(s.state.bonusMinutes,15);
        });
        test("known receipt after expiration and restart of processor",() -> {
            MemoryStore s=new MemoryStore(); DailyCommand c=cmd(DailyCommand.Type.GRANT_MINUTES,30,null);
            DailyCommandProcessor.Receipt first=run(s,c);
            equal(gate(s).execute(c,"parent-a",NOW+100,DAY).finishedAt,first.finishedAt);
            equal(s.state.bonusMinutes,30);
        });
        test("expired new command",()->{
            MemoryStore s=new MemoryStore();
            DailyCommand c=new DailyCommand(A,UUID.randomUUID().toString(),NOW-60,NOW,DAY,DailyCommand.Type.FREE_TODAY,null,null);
            equal(run(s,c).outcome,DailyCommandProcessor.Outcome.EXPIRED);equal(s.state.freeToday,false);
        });
        test("future timestamp and invalid ttl",()->{
            MemoryStore s=new MemoryStore();
            DailyCommand future=new DailyCommand(A,UUID.randomUUID().toString(),NOW+31,NOW+90,DAY,DailyCommand.Type.FREE_TODAY,null,null);
            equal(run(s,future).reason,DailyCommandProcessor.Reason.FUTURE_TIMESTAMP);
            DailyCommand tooLong=new DailyCommand(A,UUID.randomUUID().toString(),NOW,NOW+121,DAY,DailyCommand.Type.FREE_TODAY,null,null);
            equal(run(s,tooLong).reason,DailyCommandProcessor.Reason.INVALID_TTL);
        });
        test("wrong date after midnight",()->{
            MemoryStore s=new MemoryStore();
            DailyCommand c=cmd(DailyCommand.Type.RESET_TODAY,null,null);
            equal(gate(s).execute(c,"parent-a",NOW,TOMORROW).reason,DailyCommandProcessor.Reason.WRONG_DAY);
            equal(s.state.usedMs,100000L);
        });
        test("wrong TV cannot be controlled",()->{
            MemoryStore s=new MemoryStore();
            DailyCommand c=new DailyCommand(B,UUID.randomUUID().toString(),NOW,NOW+60,DAY,DailyCommand.Type.FREE_TODAY,null,null);
            fail(DailyCommandProcessor.NotAuthorized.class,()->run(s,c));equal(s.receipts.size(),0);
        });
        test("unauthorized actor",()->{
            MemoryStore s=new MemoryStore();DailyCommand c=cmd(DailyCommand.Type.FREE_TODAY,null,null);
            fail(DailyCommandProcessor.NotAuthorized.class,()->gate(s).execute(c,"stranger",NOW,DAY));
            equal(s.state.freeToday,false);
        });
        test("revoked actor cannot replay receipt",()->{
            MemoryStore s=new MemoryStore();DailyCommand c=cmd(DailyCommand.Type.GRANT_MINUTES,15,null);
            run(s,c);s.actors.remove("parent-a");
            fail(DailyCommandProcessor.NotAuthorized.class,()->run(s,c));
        });
        test("other controller cannot read receipt",()->{
            MemoryStore s=new MemoryStore();s.actors.add("parent-b");DailyCommand c=cmd(DailyCommand.Type.GRANT_MINUTES,15,null);
            run(s,c);fail(DailyCommandProcessor.NotAuthorized.class,()->gate(s).execute(c,"parent-b",NOW,DAY));
        });
        test("independent TV state",()->{
            MemoryStore s=new MemoryStore(),t=new MemoryStore();
            run(s,cmd(DailyCommand.Type.GRANT_MINUTES,60,null));equal(t.state.bonusMinutes,0);
        });
        test("free today does not override manual lock",()->{
            MemoryStore s=new MemoryStore();run(s,cmd(DailyCommand.Type.SET_MANUAL_LOCK,null,true));
            run(s,cmd(DailyCommand.Type.FREE_TODAY,null,null));equal(s.state.freeToday,true);equal(s.state.manualLock,true);
            run(s,cmd(DailyCommand.Type.SET_MANUAL_LOCK,null,false));equal(s.state.manualLock,false);
        });
        test("reset preserves bonus, free and rest state",()->{
            MemoryStore s=new MemoryStore();run(s,cmd(DailyCommand.Type.GRANT_MINUTES,15,null));
            run(s,cmd(DailyCommand.Type.FREE_TODAY,null,null));run(s,cmd(DailyCommand.Type.SET_MANUAL_LOCK,null,true));
            run(s,cmd(DailyCommand.Type.RESET_TODAY,null,null));
            equal(s.state.usedMs,0L);equal(s.state.bonusMinutes,15);equal(s.state.freeToday,true);
            equal(s.state.manualLock,true);equal(s.state.restUntilMs,300L);
        });
        test("break end clears session only",()->{
            MemoryStore s=new MemoryStore();run(s,cmd(DailyCommand.Type.END_BREAK,null,null));
            equal(s.state.restUntilMs,0L);equal(s.state.sessionUsedMs,0L);equal(s.state.lastViewedMs,0L);
            equal(s.state.usedMs,100000L);
        });
        test("grant overage matches upstream",()->{
            MemoryStore s=new MemoryStore();s.state=new DailyState(DAY,90,0,6_000_001L,false,false,0,0,0);
            run(s,cmd(DailyCommand.Type.GRANT_MINUTES,15,null));equal(s.state.bonusMinutes,26);
            if(s.state.remainingMs()<900000L)throw new AssertionError("grant too small");
        });
        test("unlimited is distinct from expired",()->{
            DailyState s=new DailyState(DAY,0,0,100000,false,false,0,0,0);equal(s.remainingMs(),null);
            DailyState t=new DailyState(DAY,15,0,900000,false,false,0,0,0);equal(t.remainingMs(),0L);
        });
        test("receipt failure rolls back mutation then retry works",()->{
            MemoryStore s=new MemoryStore();s.failReceipt=true;
            DailyCommand c=cmd(DailyCommand.Type.GRANT_MINUTES,60,null);
            fail(IllegalStateException.class,()->run(s,c));
            equal(s.state.bonusMinutes,0);equal(s.receipts.size(),0);
            s.failReceipt=false;run(s,c);equal(s.state.bonusMinutes,60);
        });
        test("malformed grant, uuid and calendar date rejected",()->{
            fail(IllegalArgumentException.class,()->cmd(DailyCommand.Type.GRANT_MINUTES,20,null));
            fail(IllegalArgumentException.class,()->new DailyCommand(A,"bad",NOW,NOW+60,DAY,DailyCommand.Type.FREE_TODAY,null,null));
            fail(IllegalArgumentException.class,()->new DailyCommand(A,UUID.randomUUID().toString(),NOW,NOW+60,"2026-02-30",DailyCommand.Type.FREE_TODAY,null,null));
            fail(IllegalArgumentException.class,()->cmd(DailyCommand.Type.SET_MANUAL_LOCK,null,null));
            fail(IllegalArgumentException.class,()->cmd(DailyCommand.Type.FREE_TODAY,15,null));
        });
        test("overflow fails closed",()->{
            MemoryStore s=new MemoryStore();s.state=new DailyState(DAY,90,Integer.MAX_VALUE-361,100,false,false,0,0,0);
            fail(IllegalStateException.class,()->run(s,cmd(DailyCommand.Type.GRANT_MINUTES,60,null)));
            equal(s.state.bonusMinutes,Integer.MAX_VALUE-361);equal(s.receipts.size(),0);
        });
        test("restored receipt validates status and identifiers",()->{
            MemoryStore s=new MemoryStore(); DailyCommand c=cmd(DailyCommand.Type.FREE_TODAY,null,null);
            DailyCommandProcessor.Receipt r=run(s,c);
            DailyCommandProcessor.Receipt restored=DailyCommandProcessor.Receipt.restore(r.deviceId,r.commandId,r.outcome,r.reason,r.policyRevision,r.finishedAt);
            equal(restored.finishedAt,r.finishedAt);
            fail(IllegalArgumentException.class,()->DailyCommandProcessor.Receipt.restore(A,c.commandId,DailyCommandProcessor.Outcome.APPLIED,DailyCommandProcessor.Reason.EXPIRED,2,NOW));
        });
        System.out.println(passed+" JVM command tests passed");
    }
}
