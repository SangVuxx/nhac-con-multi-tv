package vn.nhaccon.multitv.phone;

import java.time.LocalDate;
import java.util.*;

/** Pure, session-scoped command handler. A revoked session discards all receipts and credentials. */
final class RemotePolicy {
    interface State {
        long revision();
        int limit(Policy.Group group);
        int bonus(LocalDate day, Policy.Group group);
        void setLimit(Policy.Group group, int minutes);
        boolean grant(LocalDate day, Policy.Group group, int minutes);
    }
    enum Kind { SET_LIMIT, GRANT_MINUTES }
    enum Outcome { APPLIED, CONFLICT, REJECTED }
    static final class Command {
        final UUID id;
        final Kind kind;
        final Policy.Group group;
        final int minutes;
        final long revision;
        final LocalDate day;
        Command(UUID id, Kind kind, Policy.Group group, int minutes, long revision, LocalDate day) {
            this.id=Objects.requireNonNull(id);this.kind=Objects.requireNonNull(kind);
            this.group=Objects.requireNonNull(group);this.day=Objects.requireNonNull(day);
            if(revision<0||minutes<0||minutes>1440||
                    (kind==Kind.GRANT_MINUTES&&(minutes<1||minutes>120))) throw new IllegalArgumentException("range");
            this.minutes=minutes;this.revision=revision;
        }
        boolean same(Command c) {
            return id.equals(c.id)&&kind==c.kind&&group==c.group&&minutes==c.minutes&&revision==c.revision&&day.equals(c.day);
        }
    }
    static final class Receipt {
        final Command command;
        final Outcome outcome;
        final String reason;
        Receipt(Command c,Outcome o,String reason){command=c;outcome=o;this.reason=reason;}
    }
    static final int MAX_COMMANDS=128;
    private final Map<UUID, Receipt> receipts=new HashMap<>();
    Receipt execute(Command command, State state, LocalDate now) {
        Receipt prior=receipts.get(command.id);
        if(prior!=null) {
            if(!prior.command.same(command)) throw new IllegalArgumentException("command id reused");
            return prior;
        }
        // Never evict an ID while the session is live.
        if(receipts.size()>=MAX_COMMANDS) return new Receipt(command,Outcome.REJECTED,"SESSION_LIMIT");
        Outcome result;
        String reason;
        if(!now.equals(command.day)||command.revision!=state.revision()) {
            result=Outcome.CONFLICT;reason="STALE_POLICY_OR_DAY";
        } else if(command.kind==Kind.SET_LIMIT) {
            state.setLimit(command.group,command.minutes);result=Outcome.APPLIED;reason="OK";
        } else if(state.grant(now,command.group,command.minutes)) {
            result=Outcome.APPLIED;reason="OK";
        } else {
            result=Outcome.REJECTED;reason="DAILY_CAP";
        }
        Receipt receipt=new Receipt(command,result,reason);receipts.put(command.id,receipt);return receipt;
    }
}
