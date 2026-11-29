package dev.yoo.utils.lifecycle;

import java.util.concurrent.atomic.AtomicInteger;

/** Deterministic contract tests; no Android, Activity or user data. */
public final class PendingUiResultContractTest {
    private static final class Owner { final String name; Owner(String name) { this.name = name; } }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }

    private static void deliveredResultTransfersOnce() {
        PendingUiResult<Owner, String> pending = new PendingUiResult<>();
        Owner owner = new Owner("one");
        AtomicInteger delivered = new AtomicInteger();
        AtomicInteger discarded = new AtomicInteger();
        PendingUiResult.Ticket<Owner> ticket = pending.begin(owner, value -> {
            check("ok".equals(value), "wrong delivered value"); delivered.incrementAndGet();
        });
        check(pending.claim(owner) == ticket, "owner must claim its ticket");
        check(pending.complete(ticket, "ok", value -> discarded.incrementAndGet()), "delivery expected");
        check(delivered.get() == 1 && discarded.get() == 0, "resource delivered exactly once");
        check(!pending.hasPending(), "ticket should clear after delivery");
    }

    private static void wrongOwnerCannotConsume() {
        PendingUiResult<Owner, String> pending = new PendingUiResult<>();
        Owner first = new Owner("first"), second = new Owner("second");
        PendingUiResult.Ticket<Owner> ticket = pending.begin(first, value -> { });
        check(pending.claim(second) == null, "wrong owner claimed a result");
        check(pending.claim(first) == ticket, "right owner could not claim");
        pending.cancelOwner(first);
        check(!pending.complete(ticket, "late", value -> { }), "cancelled result was delivered");
    }

    private static void replacementDiscardsOldAndKeepsNew() {
        PendingUiResult<Owner, String> pending = new PendingUiResult<>();
        Owner first = new Owner("first"), second = new Owner("second");
        AtomicInteger firstDiscarded = new AtomicInteger();
        AtomicInteger secondDelivered = new AtomicInteger();
        PendingUiResult.Ticket<Owner> old = pending.begin(first, value -> { });
        PendingUiResult.Ticket<Owner> current = pending.begin(second, value -> secondDelivered.incrementAndGet());
        check(!pending.complete(old, "old", value -> firstDiscarded.incrementAndGet()), "replaced result delivered");
        check(pending.claim(second) == current, "new owner cannot claim");
        check(pending.complete(current, "new", value -> { }), "new result not delivered");
        check(firstDiscarded.get() == 1 && secondDelivered.get() == 1, "replacement ownership mismatch");
    }

    private static void cancelIsIdempotentAndLateResultDoesNotClearNewRequest() {
        PendingUiResult<Owner, String> pending = new PendingUiResult<>();
        Owner owner = new Owner("owner");
        PendingUiResult.Ticket<Owner> old = pending.begin(owner, value -> { });
        pending.cancel(old); pending.cancel(old);
        PendingUiResult.Ticket<Owner> current = pending.begin(owner, value -> { });
        check(!pending.complete(old, "late", value -> { }), "old late result delivered");
        check(pending.claim(owner) == current, "late old result cleared current request");
        pending.cancel(current);
        check(!pending.hasPending(), "cancel did not clear");
    }

    public static void main(String[] args) {
        deliveredResultTransfersOnce();
        wrongOwnerCannotConsume();
        replacementDiscardsOldAndKeepsNew();
        cancelIsIdempotentAndLateResultDoesNotClearNewRequest();
        System.out.println("Lifecycle contracts PASS: 4 tests; skipped=0");
    }
}
