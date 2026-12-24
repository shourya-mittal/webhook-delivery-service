package com.shourya.webhooks.event;

/** For a duplicate, event is the original and deliveriesCreated is 0. */
public record EventResult(Event event, int deliveriesCreated, boolean duplicate) {
}
