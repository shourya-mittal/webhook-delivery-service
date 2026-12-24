package com.shourya.webhooks.endpoint;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EndpointService {

    private final EndpointRepository endpoints;
    private final SecureRandom random = new SecureRandom();

    public EndpointService(EndpointRepository endpoints) {
        this.endpoints = endpoints;
    }

    @Transactional
    public Endpoint create(CreateEndpointRequest request) {
        String secret = request.secret() != null ? request.secret() : generateSecret();
        List<String> eventTypes = request.eventTypes() != null ? request.eventTypes() : List.of();
        return endpoints.save(new Endpoint(request.name(), request.url(), secret, eventTypes));
    }

    @Transactional(readOnly = true)
    public List<Endpoint> list() {
        return endpoints.findAllByOrderByCreatedAtDesc();
    }

    private String generateSecret() {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        return "whsec_" + HexFormat.of().formatHex(bytes);
    }
}
