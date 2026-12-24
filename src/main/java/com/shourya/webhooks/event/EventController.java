package com.shourya.webhooks.event;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/events")
public class EventController {

    private final EventService service;

    public EventController(EventService service) {
        this.service = service;
    }

    /** 202 means "saved, delivery happens later". 200 means "already had it, nothing new was created". */
    @PostMapping
    public ResponseEntity<EventResponse> create(
            @RequestHeader(name = "Idempotency-Key", required = false)
            @Pattern(regexp = "[\\x21-\\x7E]{1,255}", message = "must be 1 to 255 printable characters without spaces")
            String idempotencyKey,
            @Valid @RequestBody CreateEventRequest request) {
        EventResult result = service.ingest(idempotencyKey, request);
        return ResponseEntity
                .status(result.duplicate() ? HttpStatus.OK : HttpStatus.ACCEPTED)
                .body(EventResponse.from(result));
    }
}
