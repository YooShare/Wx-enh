package dev.yoo.compat;

/** One pending intercepted invocation; cancellation and selection compete for exactly one ownership. */
public final class GameEmojiSendToken<T> {
    private T payload;
    public GameEmojiSendToken(T payload) {
        if (payload == null) throw new IllegalArgumentException("payload");
        this.payload = payload;
    }
    public synchronized T peek() { return payload; }
    public synchronized T claim() { T value = payload; payload = null; return value; }
    public synchronized void cancel() { payload = null; }
    public synchronized boolean isPending() { return payload != null; }
}
