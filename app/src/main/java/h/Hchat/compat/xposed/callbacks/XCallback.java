package h.Hchat.compat.xposed.callbacks;

import android.os.Bundle;
import java.io.Serializable;
import java.util.concurrent.atomic.AtomicLong;

/** Module-owned callback contract; no legacy framework classes are linked. */
public abstract class XCallback implements Comparable<XCallback> {
    public static final int PRIORITY_DEFAULT = 50;
    public static final int PRIORITY_HIGHEST = 10000;
    public static final int PRIORITY_LOWEST = -10000;
    private static final AtomicLong NEXT_ORDER = new AtomicLong();
    public final int priority;
    private final long order = NEXT_ORDER.getAndIncrement();

    protected XCallback() { this(PRIORITY_DEFAULT); }
    protected XCallback(int priority) { this.priority = priority; }

    @Override public final int compareTo(XCallback other) {
        int byPriority = Integer.compare(other.priority, priority);
        return byPriority != 0 ? byPriority : Long.compare(order, other.order);
    }

    public static class Param {
        private Bundle extra;
        public synchronized Bundle getExtra() {
            if (extra == null) extra = new Bundle();
            return extra;
        }
        public synchronized void setObjectExtra(String key, Object value) {
            getExtra().putSerializable(key, new ObjectExtra(value));
        }
        public synchronized Object getObjectExtra(String key) {
            if (extra == null) return null;
            Object value = extra.getSerializable(key);
            return value instanceof ObjectExtra ? ((ObjectExtra) value).value : null;
        }
    }

    /** Extras remain process-local, just like the invocation that owns them. */
    private static final class ObjectExtra implements Serializable {
        private static final long serialVersionUID = 1L;
        final Object value;
        ObjectExtra(Object value) { this.value = value; }
    }
}
