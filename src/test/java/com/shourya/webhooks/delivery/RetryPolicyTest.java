package com.shourya.webhooks.delivery;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RetryPolicyTest {

    private final RetryPolicy policy = new RetryPolicy(new DeliveryProperties(
            10, Duration.ofSeconds(10), Duration.ofSeconds(30), 5, Duration.ofSeconds(5), Duration.ofMinutes(15)));

    @ParameterizedTest
    @CsvSource({"1, 5", "2, 10", "3, 20", "4, 40", "8, 640", "9, 900", "1000, 900"})
    void theLongestWaitDoublesUpToTheMaximum(int attempt, int seconds) {
        assertThat(policy.longestDelayAfter(attempt)).isEqualTo(Duration.ofSeconds(seconds));
    }

    @Test
    void theRealWaitIsSpreadOverTheWholeRange() {
        List<Duration> delays = Stream.generate(() -> policy.delayAfter(3)).limit(1_000).toList();

        assertThat(delays).allMatch(d -> !d.isNegative() && d.compareTo(Duration.ofSeconds(20)) <= 0);
        assertThat(delays).anyMatch(d -> d.compareTo(Duration.ofSeconds(5)) < 0);
        assertThat(delays).anyMatch(d -> d.compareTo(Duration.ofSeconds(15)) > 0);
    }

    @Test
    void knowsTheLastAttempt() {
        assertThat(policy.isLastAttempt(4)).isFalse();
        assertThat(policy.isLastAttempt(5)).isTrue();
    }
}
