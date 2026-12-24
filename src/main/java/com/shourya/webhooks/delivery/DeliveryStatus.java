package com.shourya.webhooks.delivery;

public enum DeliveryStatus {
    /** Waiting for its next attempt. */
    PENDING,
    /** Claimed by a worker until its lease ends. */
    IN_FLIGHT,
    /** The receiver replied 2xx. */
    SUCCEEDED,
    /** Out of attempts ("dead-lettered"). Kept, with its attempt log, until someone replays it. */
    DEAD
}
