package com.shourya.webhooks.delivery;

import java.time.Duration;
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
    private final RetryPolicy retryPolicy;
    private final DeliveryProperties properties;

    DeliveryWorker(DeliveryQueue queue, WebhookSender sender, RetryPolicy retryPolicy, DeliveryProperties properties) {
        this.queue = queue;
        this.sender = sender;
        this.retryPolicy = retryPolicy;
        this.properties = properties;
    }

    /** Claims one batch, sends it in parallel and waits for all of it. Returns the batch size. */
    int processBatch() {
        int abandoned = queue.deadLetterAbandoned(properties.maxAttempts());
        if (abandoned > 0) {
            log.warn("Dead-lettered {} deliveries whose worker stopped during the last attempt", abandoned);
        }
        List<ClaimedDelivery> batch =
                queue.claimDue(properties.batchSize(), properties.lease(), properties.maxAttempts());
        // Virtual threads are cheap, and these spend their time waiting for receivers.
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            batch.forEach(delivery -> threads.execute(() -> deliver(delivery)));
        } // close() waits for every task
        return batch.size();
    }

    private void deliver(ClaimedDelivery delivery) {
        try {
            AttemptResult result = sender.send(delivery);
            if (!save(delivery, result)) {
                log.warn("Ignored a late result for delivery {}: its lease had expired", delivery.id());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // shutting down; the lease will expire
        } catch (RuntimeException e) {
            log.error("Could not finish delivery {}; its lease will expire", delivery.id(), e);
        }
    }

    private boolean save(ClaimedDelivery delivery, AttemptResult result) {
        int attempt = delivery.attemptCount();
        if (result.succeeded()) {
            return queue.saveResult(delivery, result, DeliveryStatus.SUCCEEDED, Duration.ZERO);
        }
        if (retryPolicy.isLastAttempt(attempt)) {
            return queue.saveResult(delivery, result, DeliveryStatus.DEAD, Duration.ZERO);
        }
        return queue.saveResult(delivery, result, DeliveryStatus.PENDING, retryPolicy.delayAfter(attempt));
    }
}
