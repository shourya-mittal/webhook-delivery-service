package com.shourya.webhooks.event;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import tools.jackson.databind.JsonNode;

/** The payload can be any JSON. We store it and pass it on without looking inside. */
public record CreateEventRequest(

        @NotNull
        @Pattern(regexp = "[A-Za-z0-9._-]{1,100}",
                message = "must be 1 to 100 letters, digits, dots, dashes or underscores")
        String type,

        @NotNull
        JsonNode payload) {
}
