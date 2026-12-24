package com.shourya.webhooks.delivery;

import java.time.Duration;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** The app.delivery settings in application.yaml. */
@Validated
@ConfigurationProperties("app.delivery")
public record DeliveryProperties(
        @Min(1) @Max(100) int batchSize,
        @NotNull Duration requestTimeout,
        @NotNull Duration lease,
        @Min(1) int maxAttempts,
        @NotNull Duration baseDelay,
        @NotNull Duration maxDelay) {

    /** Otherwise another worker could take over a delivery that is still being sent. */
    @AssertTrue(message = "lease must be longer than request-timeout")
    public boolean isLeaseLongerThanTimeout() {
        return lease == null || requestTimeout == null || lease.compareTo(requestTimeout) > 0;
    }
}
