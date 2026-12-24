package com.shourya.webhooks.delivery;

import java.time.Instant;

/** statusCode is null when no response arrived. error is null when the attempt succeeded. */
public record AttemptResponse(Instant attemptedAt, Integer statusCode, String error, int durationMs) {

    static AttemptResponse from(Attempt a) {
        return new AttemptResponse(a.getAttemptedAt(), a.getStatusCode(), a.getError(), a.getDurationMs());
    }
}
