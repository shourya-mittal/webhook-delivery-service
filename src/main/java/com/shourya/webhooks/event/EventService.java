package com.shourya.webhooks.event;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EventService {

    private final EventRepository events;

    public EventService(EventRepository events) {
        this.events = events;
    }

    /**
     * Saves the event and its deliveries in one transaction: both are saved or neither is.
     * The caller gets an answer only after the commit, so an accepted event can't be lost.
     */
    @Transactional
    public EventResult ingest(String idempotencyKey, CreateEventRequest request) {
        Event event = new Event(idempotencyKey, request.type(), request.payload().toString());

        if (events.insertIfNew(event) == 0) {
            return new EventResult(events.findByIdempotencyKey(idempotencyKey).orElseThrow(), 0, true);
        }
        int deliveries = events.createDeliveries(event.getId(), event.getType());
        return new EventResult(event, deliveries, false);
    }
}
