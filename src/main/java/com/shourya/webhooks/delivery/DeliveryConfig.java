package com.shourya.webhooks.delivery;

import java.net.http.HttpClient;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(DeliveryProperties.class)
class DeliveryConfig {

    @Bean
    HttpClient webhookHttpClient() {
        return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                // A receiver must not be able to send our signed request on to another address.
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }
}
