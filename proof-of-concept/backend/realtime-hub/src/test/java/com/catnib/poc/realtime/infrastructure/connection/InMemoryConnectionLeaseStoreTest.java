package com.catnib.poc.realtime.infrastructure.connection;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.AcquireStatus;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.ConnectionInfo;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link InMemoryConnectionLeaseStore}. */
class InMemoryConnectionLeaseStoreTest {

  private InMemoryConnectionLeaseStore store;

  @BeforeEach
  void setUp() {
    store = new InMemoryConnectionLeaseStore();
  }

  @Test
  void acquire_allowsFirstOwnerAndRejectsDuplicateOwner() {
    ConnectionInfo sessionA = new ConnectionInfo("session-a", "instance-a", Instant.now());
    ConnectionInfo sessionB = new ConnectionInfo("session-b", "instance-b", Instant.now());

    var first = store.acquire("tenant-1", "user-1", sessionA, Duration.ofMinutes(5));
    var duplicate = store.acquire("tenant-1", "user-1", sessionB, Duration.ofMinutes(5));

    assertThat(first.status()).isEqualTo(AcquireStatus.ACQUIRED);
    assertThat(duplicate.status()).isEqualTo(AcquireStatus.ALREADY_EXISTS);
    assertThat(duplicate.existingConnection()).isEqualTo(sessionA);
  }

  @Test
  void refresh_and_release_areOwnerChecked() {
    ConnectionInfo sessionA = new ConnectionInfo("session-a", "instance-a", Instant.now());
    store.acquire("tenant-1", "user-1", sessionA, Duration.ofMinutes(5));

    assertThat(store.refreshIfOwner("tenant-1", "user-1", "session-a", Duration.ofMinutes(5)))
        .isTrue();
    assertThat(store.refreshIfOwner("tenant-1", "user-1", "session-b", Duration.ofMinutes(5)))
        .isFalse();

    assertThat(store.releaseIfOwner("tenant-1", "user-1", "session-b")).isFalse();
    assertThat(store.releaseIfOwner("tenant-1", "user-1", "session-a")).isTrue();
    assertThat(store.get("tenant-1", "user-1")).isEmpty();
  }

  @Test
  void leaseKeys_areIsolatedByTenantAndUser() {
    ConnectionInfo tenantA = new ConnectionInfo("session-a", "instance-a", Instant.now());
    ConnectionInfo tenantB = new ConnectionInfo("session-b", "instance-b", Instant.now());

    store.acquire("tenant-a", "shared-user", tenantA, Duration.ofMinutes(5));
    store.acquire("tenant-b", "shared-user", tenantB, Duration.ofMinutes(5));

    assertThat(store.get("tenant-a", "shared-user")).contains(tenantA);
    assertThat(store.get("tenant-b", "shared-user")).contains(tenantB);
  }

  @Test
  void cleanupExpiredEntries_removesStaleLeasesWithoutKeyReuse() {
    ConnectionInfo session = new ConnectionInfo("session-a", "instance-a", Instant.now());

    store.acquire("tenant-1", "user-1", session, Duration.ofMillis(1));

    assertThat(store.leaseCount()).isEqualTo(1);
    assertThat(store.cleanupExpiredEntries(Instant.now().plusSeconds(1))).isEqualTo(1);
    assertThat(store.leaseCount()).isZero();
    assertThat(store.get("tenant-1", "user-1")).isEmpty();
  }
}
