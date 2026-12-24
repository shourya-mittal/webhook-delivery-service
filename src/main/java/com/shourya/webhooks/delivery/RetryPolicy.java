package com.shourya.webhooks.delivery;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.stereotype.Component;

/**
 * Exponential backoff with full jitter.
 *
 * Backoff: the longest possible wait doubles after each failure, to give a struggling receiver room.
 * Jitter: the real wait is a random time up to that limit. Without it, deliveries that failed
 * together would all retry together and could knock the receiver over again.
 */
@Component
class RetryPolicy {

    private final DeliveryProperties properties;

    RetryPolicy(DeliveryProperties properties) {
        this.properties = properties;
    }

    boolean isLastAttempt(int attempt) {
        return attempt >= properties.maxAttempts();
    }

    Duration delayAfter(int attempt) {
        long longest = longestDelayAfter(attempt).toMillis();
        return Duration.ofMillis(ThreadLocalRandom.current().nextLong(longest + 1));
    }

    /** base, 2 x base, 4 x base, ... but never more than max-delay. */
    Duration longestDelayAfter(int attempt) {
        int doublings = Math.min(attempt - 1, 30); // stops the multiplication from overflowing
        long millis = properties.baseDelay().toMillis() * (1L << doublings);
        return Duration.ofMillis(Math.min(millis, properties.maxDelay().toMillis()));
    }
}
