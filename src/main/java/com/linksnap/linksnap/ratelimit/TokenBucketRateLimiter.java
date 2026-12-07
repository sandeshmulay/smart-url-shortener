package com.linksnap.linksnap.ratelimit;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * In-memory token-bucket rate limiter, one bucket per key.
 *
 * <p>Each key may make {@code capacity} requests in a burst; its allowance then refills
 * continuously at {@code capacity} per {@code refillPeriod}. With capacity 10 and a period
 * of one minute a client can create 10 links at once, then one more every 6 seconds.
 *
 * <p>Implemented as the generic cell rate algorithm (GCRA), which behaves exactly like a
 * token bucket but keeps a single number per key, the time at which its bucket will be
 * full again, in integer nanoseconds: no floating-point drift, and refused requests do not
 * change any state.
 *
 * <p>Memory is bounded: keys whose bucket is full again carry no information and are
 * swept, at most once per refill period. If {@code maxTrackedKeys} keys are active at once
 * (a flood from many addresses), new keys are refused until the sweep frees space. State
 * is per JVM: with several instances, each applies the limit separately.
 */
public final class TokenBucketRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(TokenBucketRateLimiter.class);

    /** Outcome of {@link #tryAcquire}; {@code retryAfter} is zero when allowed. */
    public record Decision(boolean allowed, Duration retryAfter) {

        static final Decision ALLOWED = new Decision(true, Duration.ZERO);

        /** Whole seconds to wait, rounded up and at least 1, for a {@code Retry-After} header. */
        public long retryAfterSeconds() {
            long seconds = retryAfter.toSeconds() + (retryAfter.toNanosPart() > 0 ? 1 : 0);
            return Math.max(1, seconds);
        }
    }

    /** Time one request "costs": the refill period divided by the capacity. */
    private final long emissionIntervalNanos;
    /** How far ahead of now a key's full-again time may be and still allow a request. */
    private final long burstToleranceNanos;
    private final long refillPeriodNanos;
    private final int maxTrackedKeys;
    private final Clock clock;

    /** Per key: the moment its bucket will be full again. */
    private final ConcurrentHashMap<String, Long> fullAgainAt = new ConcurrentHashMap<>();
    private final AtomicLong nextSweepAtNanos;
    private final AtomicBoolean fullWarningLogged = new AtomicBoolean();

    public TokenBucketRateLimiter(int capacity, Duration refillPeriod, int maxTrackedKeys, Clock clock) {
        if (capacity < 1 || maxTrackedKeys < 1 || refillPeriod.isZero() || refillPeriod.isNegative()) {
            throw new IllegalArgumentException("capacity, refill period and max tracked keys must be positive");
        }
        this.refillPeriodNanos = refillPeriod.toNanos();
        this.emissionIntervalNanos = Math.max(1, refillPeriodNanos / capacity);
        this.burstToleranceNanos = emissionIntervalNanos * (capacity - 1);
        this.maxTrackedKeys = maxTrackedKeys;
        this.clock = clock;
        this.nextSweepAtNanos = new AtomicLong(nowNanos() + refillPeriodNanos);
    }

    /** Takes one request from {@code key}'s allowance if there is one left. */
    public Decision tryAcquire(String key) {

        long now = nowNanos();
        sweepIfDue(now);

        if (!fullAgainAt.containsKey(key) && fullAgainAt.size() >= maxTrackedKeys) {
            sweep(now);
            if (fullAgainAt.size() >= maxTrackedKeys) {
                if (fullWarningLogged.compareAndSet(false, true)) {
                    log.warn("Rate limiter is tracking {} clients, its maximum; refusing new clients until "
                            + "idle ones expire", maxTrackedKeys);
                }
                // the next sweep frees space at the latest
                return new Decision(false, Duration.ofNanos(Math.max(0, nextSweepAtNanos.get() - now)));
            }
        }

        Decision[] decision = new Decision[1];
        fullAgainAt.compute(key, (k, fullAt) -> {
            long start = fullAt == null ? now : Math.max(fullAt, now);
            long wait = start - now - burstToleranceNanos;
            if (wait > 0) {
                decision[0] = new Decision(false, Duration.ofNanos(wait));
                return fullAt;
            }
            decision[0] = Decision.ALLOWED;
            return start + emissionIntervalNanos;
        });
        return decision[0];
    }

    /** Number of keys currently held in memory. */
    int trackedKeys() {
        return fullAgainAt.size();
    }

    private void sweepIfDue(long now) {
        long due = nextSweepAtNanos.get();
        if (now >= due && nextSweepAtNanos.compareAndSet(due, now + refillPeriodNanos)) {
            sweep(now);
        }
    }

    /** Drops keys whose bucket is full again: they behave exactly like a key never seen. */
    private void sweep(long now) {
        fullAgainAt.values().removeIf(fullAt -> fullAt <= now);
        if (fullAgainAt.size() < maxTrackedKeys) {
            fullWarningLogged.set(false);
        }
    }

    private long nowNanos() {
        Instant now = clock.instant();
        return now.getEpochSecond() * 1_000_000_000L + now.getNano();
    }
}
