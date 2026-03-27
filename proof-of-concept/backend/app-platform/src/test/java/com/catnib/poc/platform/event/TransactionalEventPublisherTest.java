package com.catnib.poc.platform.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.catnib.poc.contracts.events.ResourcePermissionsChangedEvent;
import com.catnib.poc.platform.authz.ResourceType;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class TransactionalEventPublisherTest {

  private final EventBus eventBus = mock(EventBus.class);
  private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
  private final TransactionalEventPublisher publisher =
      new TransactionalEventPublisher(eventBus, meterRegistry);

  @AfterEach
  void tearDown() {
    TransactionSynchronizationManager.clear();
    meterRegistry.clear();
  }

  @Test
  void noTransactionPublishesImmediately() {
    publisher.publishAfterCommit(event());

    verify(eventBus).publish(any(ResourcePermissionsChangedEvent.class));
  }

  @Test
  void transactionWithSynchronizationPublishesAfterCommit() {
    TransactionSynchronizationManager.setActualTransactionActive(true);
    TransactionSynchronizationManager.initSynchronization();

    publisher.publishAfterCommit(event());

    verifyNoInteractions(eventBus);
    assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);

    for (TransactionSynchronization synchronization :
        TransactionSynchronizationManager.getSynchronizations()) {
      synchronization.afterCommit();
    }

    verify(eventBus).publish(any(ResourcePermissionsChangedEvent.class));
  }

  @Test
  void transactionWithoutSynchronizationFailsClosed() {
    TransactionSynchronizationManager.setActualTransactionActive(true);

    assertThatThrownBy(() -> publisher.publishAfterCommit(event()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Transaction synchronization must be active");

    verifyNoInteractions(eventBus);
  }

  @Test
  void afterCommitFailureIsLoggedAndCounted() {
    TransactionSynchronizationManager.setActualTransactionActive(true);
    TransactionSynchronizationManager.initSynchronization();
    doThrow(new IllegalStateException("publish failed"))
        .when(eventBus)
        .publish(any(ResourcePermissionsChangedEvent.class));

    publisher.publishAfterCommit(event());

    assertThatCode(
            () -> {
              for (TransactionSynchronization synchronization :
                  TransactionSynchronizationManager.getSynchronizations()) {
                synchronization.afterCommit();
              }
            })
        .doesNotThrowAnyException();

    assertThat(meterRegistry.get("catnib.eventbus.publish-after-commit-failures").counter().count())
        .isEqualTo(1.0);
  }

  private ResourcePermissionsChangedEvent event() {
    return ResourcePermissionsChangedEvent.newBuilder()
        .setTenantId("tenant-1")
        .setResourceId("resource-1")
        .setResourceTypeEnum(ResourceType.TRANSLATION_MEMORY.toProto())
        .setReason("test")
        .build();
  }
}
