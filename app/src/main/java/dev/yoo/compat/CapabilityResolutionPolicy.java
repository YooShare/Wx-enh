package dev.yoo.compat;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Per-runtime, per-capability retry budget. A failed sibling never consumes another budget. */
public final class CapabilityResolutionPolicy {
    public enum State { UNRESOLVED, READY, NO_MATCH, FAILED }
    private static final class Attempt {
        int count;
        long nextAttempt;
        State state = State.UNRESOLVED;
    }
    private final int maximumAttempts;
    private final long retryDelayMillis;
    private final Map<String, Attempt> attempts = new LinkedHashMap<>();

    public CapabilityResolutionPolicy(int maximumAttempts, long retryDelayMillis) {
        if (maximumAttempts < 1 || retryDelayMillis < 0) throw new IllegalArgumentException();
        this.maximumAttempts = maximumAttempts;
        this.retryDelayMillis = retryDelayMillis;
    }

    public synchronized boolean tryAcquire(String capability, long now) {
        if (capability == null || capability.isEmpty()) throw new IllegalArgumentException();
        Attempt attempt = attempts.computeIfAbsent(capability, ignored -> new Attempt());
        if (attempt.state == State.READY) {
            // The caller revalidated its actual members and found they are no longer usable.
            attempt.count = 0;
            attempt.state = State.UNRESOLVED;
        }
        if (attempt.count >= maximumAttempts || now < attempt.nextAttempt) return false;
        attempt.count++;
        attempt.state = State.UNRESOLVED;
        attempt.nextAttempt = now + retryDelayMillis;
        return true;
    }

    public synchronized boolean isExhausted(String capability) {
        Attempt attempt = attempts.get(capability);
        return attempt != null && attempt.state != State.READY && attempt.count >= maximumAttempts;
    }

    public synchronized void complete(String capability, boolean ready) {
        Attempt attempt = attempts.computeIfAbsent(capability, ignored -> new Attempt());
        if (ready) attempt.state = State.READY;
        else if (attempt.state != State.FAILED) attempt.state = State.NO_MATCH;
    }

    public synchronized void fail(String capability) {
        attempts.computeIfAbsent(capability, ignored -> new Attempt()).state = State.FAILED;
    }

    public synchronized Map<String, State> snapshot() {
        Map<String, State> result = new LinkedHashMap<>();
        for (Map.Entry<String, Attempt> item : attempts.entrySet()) result.put(item.getKey(), item.getValue().state);
        return Collections.unmodifiableMap(result);
    }
}
