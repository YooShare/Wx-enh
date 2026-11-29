package dev.yoo.utils.lifecycle;

import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.function.Consumer;

/** Owner-bound pending UI result with one-shot claim and late-result discard. */
public final class PendingUiResult<O, V> {
    public static final class Ticket<O> {
        private final WeakReference<O> owner;
        private Ticket(O owner) { this.owner = new WeakReference<>(owner); }
        public O owner() { return owner.get(); }
    }

    private Ticket<O> current;
    private Consumer<V> callback;
    private boolean claimed;

    public synchronized boolean hasPending() {
        if (current != null && current.owner() == null) clear();
        return current != null;
    }

    public synchronized Ticket<O> begin(O owner, Consumer<V> listener) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(listener, "listener");
        clear();
        current = new Ticket<>(owner);
        callback = listener;
        return current;
    }

    public synchronized Ticket<O> claim(O owner) {
        if (current == null || claimed || current.owner() != owner) return null;
        claimed = true;
        return current;
    }

    public synchronized void cancelOwner(O owner) {
        if (current != null && current.owner() == owner) clear();
    }

    public synchronized void cancel(Ticket<O> ticket) {
        if (ticket != null && current == ticket) clear();
    }

    public boolean complete(Ticket<O> ticket, V value, Consumer<V> discard) {
        Consumer<V> listener;
        synchronized (this) {
            if (ticket == null || current != ticket || ticket.owner() == null || !claimed) {
                if (discard != null) discard.accept(value);
                return false;
            }
            listener = callback;
            clear();
        }
        if (listener == null) {
            if (discard != null) discard.accept(value);
            return false;
        }
        listener.accept(value);
        return true;
    }

    private void clear() {
        current = null;
        callback = null;
        claimed = false;
    }
}
