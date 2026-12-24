package com.shourya.webhooks.delivery;

import java.util.List;
import java.util.UUID;

import org.springframework.data.repository.Repository;

/** Extends the bare Repository type, so it has only the method we use. */
public interface AttemptRepository extends Repository<Attempt, Long> {

    List<Attempt> findByDeliveryIdOrderById(UUID deliveryId);
}
