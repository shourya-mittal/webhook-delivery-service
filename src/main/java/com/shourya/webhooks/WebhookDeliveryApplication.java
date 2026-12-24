package com.shourya.webhooks;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

// We use an API key, so turn off the default user and generated password.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class WebhookDeliveryApplication {

    public static void main(String[] args) {
        SpringApplication.run(WebhookDeliveryApplication.class, args);
    }
}
