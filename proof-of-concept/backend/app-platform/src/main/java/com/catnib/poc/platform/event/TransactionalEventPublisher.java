package com.catnib.poc.platform.event;

import com.google.protobuf.Message;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Publishes protobuf domain events with after-commit transaction semantics.
 *
 * <p>Events are deferred to {@link TransactionSynchronization#afterCommit()} when a transaction is
 * active. If no transaction is active, events are published immediately.
 */
@Component
public class TransactionalEventPublisher {

  private static final Logger log = LoggerFactory.getLogger(TransactionalEventPublisher.class);

  private final EventBus eventBus;
  private final Counter publishAfterCommitFailures;

  public TransactionalEventPublisher(EventBus eventBus, MeterRegistry meterRegistry) {
    this.eventBus = eventBus;
    this.publishAfterCommitFailures =
        Counter.builder("catnib.eventbus.publish-after-commit-failures")
            .description("Count of EventBus publish failures from after-commit callbacks")
            .register(meterRegistry);
  }

  /** Publishes an event immediately or after commit based on current transaction state. */
  public <E extends Message> void publishAfterCommit(E event) {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      eventBus.publish(event);
      return;
    }

    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      String eventType = event.getClass().getSimpleName();
      log.error(
          "Refusing to publish {} before commit because transaction synchronization is inactive",
          eventType);
      throw new IllegalStateException(
          "Transaction synchronization must be active when publishing " + eventType);
    }

    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            try {
              eventBus.publish(event);
            } catch (Throwable t) {
              publishAfterCommitFailures.increment();
              log.error(
                  "Failed to publish {} after commit: {}",
                  event.getClass().getSimpleName(),
                  t.getMessage(),
                  t);
            }
          }
        });
  }
}
