package com.shourya.webhooks.delivery;

import java.util.List;
import java.util.UUID;

import com.shourya.webhooks.error.ConflictException;
import com.shourya.webhooks.error.NotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeliveryService {

    private final DeliveryRepository deliveries;
    private final AttemptRepository attempts;
    private final DeliveryQueue queue;

    public DeliveryService(DeliveryRepository deliveries, AttemptRepository attempts, DeliveryQueue queue) {
        this.deliveries = deliveries;
        this.attempts = attempts;
        this.queue = queue;
    }

    /** A null status means all of them. */
    @Transactional(readOnly = true)
    public Page<DeliveryResponse> list(DeliveryStatus status, int page, int size) {
        PageRequest request = PageRequest.of(page, size);
        return status == null ? deliveries.findPage(request) : deliveries.findPageByStatus(status, request);
    }

    @Transactional(readOnly = true)
    public List<Attempt> attempts(UUID deliveryId) {
        if (!deliveries.existsById(deliveryId)) {
            throw notFound(deliveryId);
        }
        return attempts.findByDeliveryIdOrderById(deliveryId);
    }

    /** Puts a dead delivery back in the queue with a fresh set of attempts. */
    @Transactional
    public DeliveryResponse replay(UUID deliveryId) {
        boolean replayed = queue.replay(deliveryId);
        DeliveryResponse delivery = deliveries.findResponse(deliveryId).orElseThrow(() -> notFound(deliveryId));
        if (!replayed) {
            throw new ConflictException("Only DEAD deliveries can be replayed. This one is " + delivery.status() + ".");
        }
        return delivery;
    }

    private static NotFoundException notFound(UUID deliveryId) {
        return new NotFoundException("No delivery has the id " + deliveryId + ".");
    }
}
