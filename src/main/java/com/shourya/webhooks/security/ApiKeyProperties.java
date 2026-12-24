package com.shourya.webhooks.security;

import jakarta.validation.constraints.NotBlank;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Reads app.api-key. @Validated makes startup fail if it is missing. */
@Validated
@ConfigurationProperties("app")
public record ApiKeyProperties(@NotBlank(message = "set the API_KEY environment variable") String apiKey) {

    @Override
    public String toString() {
        return "ApiKeyProperties[apiKey=hidden]";
    }
}
