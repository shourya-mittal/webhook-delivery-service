package com.shourya.webhooks.delivery;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the worker in the background. Tests turn this off and call the worker themselves. */
@Component
@EnableScheduling
@ConditionalOnBooleanProperty("app.delivery.worker-enabled")
class DeliveryScheduler {

    private final DeliveryWorker worker;
    private volatile boolean stopping;

    DeliveryScheduler(DeliveryWorker worker) {
        this.worker = worker;
    }

    /** Keeps going while there is work, then waits for poll-interval before looking again. */
    @Scheduled(fixedDelayString = "${app.delivery.poll-interval}")
    void poll() {
        while (!stopping && worker.processBatch() > 0) {
            // processBatch did the work
        }
    }

    /** On shutdown, finish the current batch but don't claim another. */
    @EventListener(ContextClosedEvent.class)
    void stop() {
        stopping = true;
    }
}
