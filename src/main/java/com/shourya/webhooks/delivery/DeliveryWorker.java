package com.shourya.webhooks.delivery;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Claim, send, save. Each step uses the database briefly or not at all, and no transaction
 * is open during the HTTP request, so a slow receiver never holds a database connection.
 */
@Component
class DeliveryWorker {

    private static final Logger log = LoggerFactory.getLogger(DeliveryWorker.class);

    private final DeliveryQueue queue;
    private final WebhookSender sender;
    private final DeliveryProperties properties;

    DeliveryWorker(DeliveryQueue queue, WebhookSender sender, DeliveryProperties properties) {
        this.queue = queue;
        this.sender = sender;
        this.properties = properties;
    }

    /** Claims one batch, sends it in parallel and waits for all of it. Returns the batch size. */
    int processBatch() {
        List<ClaimedDelivery> batch = queue.claimDue(properties.batchSize(), properties.lease());
        // Virtual threads are cheap, and these spend their time waiting for receivers.
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            batch.forEach(delivery -> threads.execute(() -> deliver(delivery)));
        } // close() waits for every task
        return batch.size();
    }

    private void deliver(ClaimedDelivery delivery) {
        try {
            AttemptResult result = sender.send(delivery);
            if (!queue.saveResult(delivery, result, properties.retryDelay())) {
                log.warn("Ignored a late result for delivery {}: its lease had expired", delivery.id());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // shutting down; the lease will expire and it will be sent again
        } catch (RuntimeException e) {
            log.error("Could not finish delivery {}; it will be sent again when its lease expires", delivery.id(), e);
        }
    }
}
