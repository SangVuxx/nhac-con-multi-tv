package vn.nhaccon.multitv.tv.control;

import java.util.Objects;

/**
 * TV command gate: no networking or Android permissions. An authenticated transport supplies
 * controller identity; a trusted TV clock supplies time/date. The future durable adapter MUST
 * atomically commit both state and receipt, and never return before commit succeeds.
 */
public final class DailyCommandProcessor {
    public enum Outcome { APPLIED, REJECTED, EXPIRED }
    public enum Reason { OK, EXPIRED, FUTURE_TIMESTAMP, INVALID_TTL, WRONG_DAY, ID_REUSED }

    public static final class Receipt {
        public final String deviceId, commandId;
        public final Outcome outcome;
        public final Reason reason;
        public final long policyRevision, finishedAt;

        Receipt(DailyCommand c, Outcome outcome, Reason reason, long revision, long finishedAt) {
            this(c.deviceId, c.commandId, outcome, reason, revision, finishedAt);
        }

        private Receipt(String deviceId, String commandId, Outcome outcome, Reason reason, long revision, long finishedAt) {
            this.deviceId = DailyCommand.canonicalUuid(deviceId);
            this.commandId = DailyCommand.canonicalUuid(commandId);
            this.outcome = Objects.requireNonNull(outcome);
            this.reason = Objects.requireNonNull(reason);
            if (revision < 0 || revision > 9007199254740991L || finishedAt < 0 || finishedAt > 253402300799L)
                throw new IllegalArgumentException("Invalid persisted receipt");
            if ((outcome == Outcome.APPLIED) != (reason == Reason.OK)
                    || (outcome == Outcome.EXPIRED) != (reason == Reason.EXPIRED))
                throw new IllegalArgumentException("Invalid receipt status");
            this.policyRevision = revision; this.finishedAt = finishedAt;
        }

        /** For restoring a receipt from the local transaction journal, not from a network peer. */
        public static Receipt restore(String deviceId, String commandId, Outcome outcome, Reason reason,
                                      long revision, long finishedAt) {
            return new Receipt(deviceId, commandId, outcome, reason, revision, finishedAt);
        }
    }

    public static final class StoredReceipt {
        public final String actorId, fingerprint;
        public final Receipt receipt;
        public StoredReceipt(String actorId, String fingerprint, Receipt receipt) {
            this.actorId = Objects.requireNonNull(actorId);
            this.fingerprint = Objects.requireNonNull(fingerprint);
            this.receipt = Objects.requireNonNull(receipt);
        }
    }

    public interface Work<T> { T execute(Transaction transaction); }
    public interface Store {
        /** The adapter must isolate concurrent writers, rollback on any exception and commit before returning. */
        <T> T transaction(Work<T> work);
    }

    public interface Transaction {
        boolean authorized(String authenticatedActor);
        long policyRevision();
        StoredReceipt findReceipt(String commandId);
        DailyState loadDay(String localDate);
        void saveDay(DailyState state);
        void insertReceipt(String commandId, StoredReceipt receipt);
    }

    public static final class NotAuthorized extends RuntimeException {
        public NotAuthorized() { super("Not authorized"); }
    }

    private final String localDeviceId;
    private final Store store;

    public DailyCommandProcessor(String localDeviceId, Store store) {
        this.localDeviceId = DailyCommand.canonicalUuid(localDeviceId);
        this.store = Objects.requireNonNull(store);
    }

    public Receipt execute(DailyCommand c, String authenticatedActor, long now, String localDay) {
        Objects.requireNonNull(c);
        DailyCommand.validDate(localDay);
        if (now < 0 || now > 253402300799L) throw new IllegalArgumentException("Invalid TV clock");
        if (!localDeviceId.equals(c.deviceId) || authenticatedActor == null || authenticatedActor.isEmpty())
            throw new NotAuthorized();
        return store.transaction(tx -> {
            // Authorization before receipt lookup: revoked/unpaired actors cannot retrieve old receipts.
            if (!tx.authorized(authenticatedActor)) throw new NotAuthorized();
            String hash = c.fingerprint();
            StoredReceipt prior = tx.findReceipt(c.commandId);
            if (prior != null) {
                if (!prior.actorId.equals(authenticatedActor)) throw new NotAuthorized();
                if (prior.fingerprint.equals(hash)) return prior.receipt;
                return receipt(c, Outcome.REJECTED, Reason.ID_REUSED, tx, now);
            }

            Receipt result;
            long lifetime = c.expiresAt - c.issuedAt;
            if (lifetime <= 0 || lifetime > 120)
                result = receipt(c, Outcome.REJECTED, Reason.INVALID_TTL, tx, now);
            else if (c.issuedAt > now + 30)
                result = receipt(c, Outcome.REJECTED, Reason.FUTURE_TIMESTAMP, tx, now);
            else if (c.expiresAt <= now)
                result = receipt(c, Outcome.EXPIRED, Reason.EXPIRED, tx, now);
            else if (!c.targetDate.equals(localDay))
                result = receipt(c, Outcome.REJECTED, Reason.WRONG_DAY, tx, now);
            else {
                DailyState current = tx.loadDay(localDay);
                if (!localDay.equals(current.localDate)) throw new IllegalStateException("Wrong day from persistence");
                tx.saveDay(current.apply(c));
                result = receipt(c, Outcome.APPLIED, Reason.OK, tx, now);
            }
            tx.insertReceipt(c.commandId, new StoredReceipt(authenticatedActor, hash, result));
            return result;
        });
    }

    private Receipt receipt(DailyCommand c, Outcome outcome, Reason reason, Transaction tx, long now) {
        return new Receipt(c, outcome, reason, tx.policyRevision(), now);
    }
}
