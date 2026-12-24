package com.shourya.webhooks.endpoint;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Only url is required. A null passes every constraint except @NotBlank and @NotNull. */
public record CreateEndpointRequest(

        @NotBlank
        @Size(max = 2048)
        @HttpUrl
        String url,

        @Size(max = 100)
        @Pattern(regexp = "\\P{Cntrl}*", message = "must not contain control characters")
        String name,

        @Size(max = 50)
        List<@NotNull @Pattern(regexp = "[A-Za-z0-9._-]{1,100}",
                message = "must be 1 to 100 letters, digits, dots, dashes or underscores") String> eventTypes,

        @Pattern(regexp = "[\\x21-\\x7E]{16,200}", message = "must be 16 to 200 printable characters without spaces")
        String secret) {

    /** Records print every field by default, which would put the secret in logs. */
    @Override
    public String toString() {
        return "CreateEndpointRequest[url=" + url + ", name=" + name + ", eventTypes=" + eventTypes + "]";
    }
}
