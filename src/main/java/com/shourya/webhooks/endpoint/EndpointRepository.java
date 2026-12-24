package com.shourya.webhooks.endpoint;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface EndpointRepository extends JpaRepository<Endpoint, UUID> {

    /** Spring Data writes the SQL from this method's name. */
    List<Endpoint> findAllByOrderByCreatedAtDesc();
}
