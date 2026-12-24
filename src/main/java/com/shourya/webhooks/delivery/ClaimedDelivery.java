package com.shourya.webhooks.delivery;

import java.time.Instant;
import java.util.UUID;

/** Everything needed to send one delivery, read in the same statement that claims it. */
record ClaimedDelivery(
        UUID id,
        UUID claimToken,
        int attemptCount,
        UUID eventId,
        String type,
        String payload,
        Instant eventCreatedAt,
        String url,
        String secret) {

    @Override
    public String toString() {
        return "ClaimedDelivery[id=" + id + ", attempt=" + attemptCount + "]"; // never the secret
    }
}
