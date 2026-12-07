package com.linksnap.linksnap.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.linksnap.linksnap.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class TokenBucketRateLimiterTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T10:00:00Z"));

    /** 10 per minute: a burst of 10, then one more every 6 seconds. */
    private final TokenBucketRateLimiter limiter =
            new TokenBucketRateLimiter(10, Duration.ofMinutes(1), 1000, clock);

    @Test
    void allowsABurstUpToCapacityThenRefuses() {
        for (int i = 0; i < 10; i++) {
            assertThat(limiter.tryAcquire("203.0.113.1").allowed()).as("request %d", i + 1).isTrue();
        }

        TokenBucketRateLimiter.Decision refused = limiter.tryAcquire("203.0.113.1");

        assertThat(refused.allowed()).isFalse();
        assertThat(refused.retryAfter()).isEqualTo(Duration.ofSeconds(6));
        assertThat(refused.retryAfterSeconds()).isEqualTo(6);
    }

    @Test
    void refillsContinuously() {
        drain("203.0.113.1");

        clock.advance(Duration.ofSeconds(5));
        TokenBucketRateLimiter.Decision stillRefused = limiter.tryAcquire("203.0.113.1");
        assertThat(stillRefused.allowed()).isFalse();
        assertThat(stillRefused.retryAfterSeconds()).isEqualTo(1);

        clock.advance(Duration.ofSeconds(1));
        assertThat(limiter.tryAcquire("203.0.113.1").allowed()).isTrue();
        assertThat(limiter.tryAcquire("203.0.113.1").allowed()).isFalse();

        clock.advance(Duration.ofMinutes(5));
        for (int i = 0; i < 10; i++) {
            assertThat(limiter.tryAcquire("203.0.113.1").allowed()).isTrue();
        }
        assertThat(limiter.tryAcquire("203.0.113.1").allowed()).as("refill is capped at capacity").isFalse();
    }

    @Test
    void retryAfterIsRoundedUpToWholeSeconds() {
        drain("203.0.113.1");
        clock.advance(Duration.ofMillis(500));

        TokenBucketRateLimiter.Decision refused = limiter.tryAcquire("203.0.113.1");

        assertThat(refused.retryAfter()).isEqualTo(Duration.ofMillis(5500));
        assertThat(refused.retryAfterSeconds()).isEqualTo(6);
    }

    @Test
    void refusedRequestsDoNotDelayTheRefill() {
        drain("203.0.113.1");
        for (int i = 0; i < 100; i++) {
            limiter.tryAcquire("203.0.113.1");
        }

        clock.advance(Duration.ofSeconds(6));

        assertThat(limiter.tryAcquire("203.0.113.1").allowed()).isTrue();
    }

    @Test
    void eachKeyHasItsOwnAllowance() {
        drain("203.0.113.1");

        assertThat(limiter.tryAcquire("203.0.113.1").allowed()).isFalse();
        assertThat(limiter.tryAcquire("203.0.113.2").allowed()).isTrue();
    }

    @Test
    void idleKeysAreForgottenOnceRefilled() {
        limiter.tryAcquire("203.0.113.1");
        drain("203.0.113.2");
        assertThat(limiter.trackedKeys()).isEqualTo(2);

        clock.advance(Duration.ofMinutes(1));
        limiter.tryAcquire("203.0.113.3");

        assertThat(limiter.trackedKeys()).isEqualTo(1);
    }

    @Test
    void refusesNewKeysWhenTrackingTheMaximumButKeepsServingKnownOnes() {
        TokenBucketRateLimiter small = new TokenBucketRateLimiter(10, Duration.ofMinutes(1), 2, clock);
        small.tryAcquire("203.0.113.1");
        small.tryAcquire("203.0.113.2");

        TokenBucketRateLimiter.Decision newcomer = small.tryAcquire("203.0.113.3");

        assertThat(newcomer.allowed()).isFalse();
        assertThat(newcomer.retryAfterSeconds()).isBetween(1L, 60L);
        assertThat(small.tryAcquire("203.0.113.1").allowed()).isTrue();

        clock.advance(Duration.ofMinutes(1));
        assertThat(small.tryAcquire("203.0.113.3").allowed()).as("space freed once idle keys refill").isTrue();
    }

    @Test
    void concurrentRequestsNeverExceedTheAllowance() throws Exception {
        List<Callable<Boolean>> calls = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            calls.add(() -> limiter.tryAcquire("203.0.113.9").allowed());
        }

        ExecutorService pool = Executors.newFixedThreadPool(16);
        int allowed = 0;
        try {
            for (Future<Boolean> result : pool.invokeAll(calls)) {
                allowed += result.get() ? 1 : 0;
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(allowed).isEqualTo(10);
    }

    @Test
    void rejectsNonsensicalSettings() {
        assertThatThrownBy(() -> new TokenBucketRateLimiter(0, Duration.ofMinutes(1), 10, clock))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TokenBucketRateLimiter(10, Duration.ZERO, 10, clock))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TokenBucketRateLimiter(10, Duration.ofMinutes(1), 0, clock))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private void drain(String key) {
        for (int i = 0; i < 10; i++) {
            assertThat(limiter.tryAcquire(key).allowed()).isTrue();
        }
    }
}
