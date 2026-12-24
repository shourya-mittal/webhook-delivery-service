package com.shourya.webhooks.endpoint;

import java.util.List;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/endpoints")
public class EndpointController {

    private final EndpointService service;

    public EndpointController(EndpointService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreatedEndpointResponse create(@Valid @RequestBody CreateEndpointRequest request) {
        return CreatedEndpointResponse.from(service.create(request));
    }

    @GetMapping
    public List<EndpointResponse> list() {
        return service.list().stream().map(EndpointResponse::from).toList();
    }
}
