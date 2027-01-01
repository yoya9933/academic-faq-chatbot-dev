package edu.ncku.faqchatbot.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimiterTest {

    @Test
    void shouldAllowUpToLimitWithinWindowAndResetAfterWindow() {
        RateLimiter limiter = new RateLimiter(2, 1000);

        assertThat(limiter.tryAcquire("client-a", 0)).isTrue();
        assertThat(limiter.tryAcquire("client-a", 100)).isTrue();
        assertThat(limiter.tryAcquire("client-a", 200)).isFalse();
        assertThat(limiter.tryAcquire("client-b", 200)).isTrue();
        assertThat(limiter.tryAcquire("client-a", 999)).isFalse();
        assertThat(limiter.tryAcquire("client-a", 1000)).isTrue();
        assertThat(limiter.tryAcquire("client-a", 1001)).isTrue();
        assertThat(limiter.tryAcquire("client-a", 1002)).isFalse();
    }

    @Test
    void shouldTreatDisabledLimitAsUnlimited() {
        RateLimiter limiter = new RateLimiter(0, 1000);

        for (int i = 0; i < 100; i++) {
            assertThat(limiter.tryAcquire("client", i)).isTrue();
        }
    }

    @Test
    void shouldHandleNullKeyAndBackwardClockSafely() {
        RateLimiter limiter = new RateLimiter(1, 1000);

        assertThat(limiter.tryAcquire(null, 5000)).isTrue();
        assertThat(limiter.tryAcquire("", 5001)).isFalse();
        assertThat(limiter.tryAcquire("unknown", 1000)).isTrue();
    }
}
