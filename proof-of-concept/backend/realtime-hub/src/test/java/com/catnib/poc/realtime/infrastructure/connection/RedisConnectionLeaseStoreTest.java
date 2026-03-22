package com.catnib.poc.realtime.infrastructure.connection;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.AcquireResult;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.AcquireStatus;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.ConnectionInfo;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.SetArgs;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/** Integration tests for {@link RedisConnectionLeaseStore}. */
@Testcontainers
@DisplayName("RedisConnectionLeaseStore")
@SuppressWarnings({"NullAway.Init", "resource"})
class RedisConnectionLeaseStoreTest {

  private static final int REDIS_PORT = 6379;

  @Container
  private static final GenericContainer<?> redisContainer =
      new GenericContainer<>(DockerImageName.parse("redis:8.4.0")).withExposedPorts(REDIS_PORT);

  private static LettuceConnectionFactory connectionFactory;
  private static StringRedisTemplate redisTemplate;
  private static RedisClient nativeClient;

  private RedisConnectionLeaseStore store;

  @BeforeAll
  static void setUpContainer() {
    connectionFactory =
        new LettuceConnectionFactory(
            redisContainer.getHost(), redisContainer.getMappedPort(REDIS_PORT));
    connectionFactory.afterPropertiesSet();
    redisTemplate = new StringRedisTemplate(connectionFactory);
    redisTemplate.afterPropertiesSet();
    nativeClient =
        RedisClient.create(
            RedisURI.create(redisContainer.getHost(), redisContainer.getMappedPort(REDIS_PORT)));
  }

  @AfterAll
  static void tearDownContainer() {
    if (nativeClient != null) {
      nativeClient.shutdown();
    }
    if (connectionFactory != null) {
      connectionFactory.destroy();
    }
  }

  @BeforeEach
  void setUp() {
    flushDb();
    store = new RedisConnectionLeaseStore(redisTemplate);
  }

  @Test
  void acquire_isAtomicUnderParallelRace() throws Exception {
    int attempts = 20;
    ExecutorService executor = Executors.newFixedThreadPool(attempts);
    try {
      CountDownLatch ready = new CountDownLatch(attempts);
      CountDownLatch start = new CountDownLatch(1);
      List<Future<ConnectionLeaseStore.AcquireResult>> futures = new ArrayList<>();

      for (int i = 0; i < attempts; i++) {
        String sessionId = "session-" + i;
        futures.add(
            executor.submit(
                () -> {
                  ready.countDown();
                  start.await(5, TimeUnit.SECONDS);
                  ConnectionInfo info =
                      new ConnectionInfo(sessionId, "instance-" + sessionId, Instant.now());
                  return store.acquire("tenant-1", "user-1", info, Duration.ofMinutes(5));
                }));
      }

      assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
      start.countDown();

      int acquiredCount = 0;
      List<String> acquiredSessions = new ArrayList<>();
      for (Future<ConnectionLeaseStore.AcquireResult> future : futures) {
        ConnectionLeaseStore.AcquireResult result = future.get(5, TimeUnit.SECONDS);
        if (result.status() == AcquireStatus.ACQUIRED) {
          acquiredCount++;
          ConnectionInfo active = store.get("tenant-1", "user-1").orElseThrow();
          acquiredSessions.add(active.sessionId());
        } else {
          assertThat(result.existingConnection()).isNotNull();
        }
      }

      assertThat(acquiredCount).isEqualTo(1);
      assertThat(acquiredSessions).hasSize(1);
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  void refreshAndRelease_areOwnerChecked() {
    ConnectionInfo owner = new ConnectionInfo("session-owner", "instance-a", Instant.now());
    store.acquire("tenant-1", "user-1", owner, Duration.ofMinutes(5));

    assertThat(store.refreshIfOwner("tenant-1", "user-1", "session-owner", Duration.ofMinutes(5)))
        .isTrue();
    assertThat(store.refreshIfOwner("tenant-1", "user-1", "session-other", Duration.ofMinutes(5)))
        .isFalse();

    assertThat(store.releaseIfOwner("tenant-1", "user-1", "session-other")).isFalse();
    assertThat(store.releaseIfOwner("tenant-1", "user-1", "session-owner")).isTrue();
    assertThat(store.get("tenant-1", "user-1")).isEmpty();
  }

  @Test
  void leaseKeys_areIsolatedByTenantAndUser() {
    ConnectionInfo tenantA = new ConnectionInfo("session-a", "instance-a", Instant.now());
    ConnectionInfo tenantB = new ConnectionInfo("session-b", "instance-b", Instant.now());

    store.acquire("tenant-a", "shared-user", tenantA, Duration.ofMinutes(5));
    store.acquire("tenant-b", "shared-user", tenantB, Duration.ofMinutes(5));

    assertThat(store.get("tenant-a", "shared-user"))
        .isPresent()
        .get()
        .satisfies(
            info -> {
              assertThat(info.sessionId()).isEqualTo("session-a");
              assertThat(info.instanceId()).isEqualTo("instance-a");
            });
    assertThat(store.get("tenant-b", "shared-user"))
        .isPresent()
        .get()
        .satisfies(
            info -> {
              assertThat(info.sessionId()).isEqualTo("session-b");
              assertThat(info.instanceId()).isEqualTo("instance-b");
            });
  }

  @Test
  void acquire_whenReportedAcquired_persistsRetrievableLease() {
    ConnectionInfo info = new ConnectionInfo("session-owner", "instance-a", Instant.now());

    AcquireResult result = store.acquire("tenant-1", "user-1", info, Duration.ofMinutes(5));

    assertThat(result.status()).isEqualTo(AcquireStatus.ACQUIRED);
    assertThat(store.get("tenant-1", "user-1"))
        .isPresent()
        .get()
        .satisfies(
            active -> {
              assertThat(active.sessionId()).isEqualTo(info.sessionId());
              assertThat(active.instanceId()).isEqualTo(info.instanceId());
            });
  }

  @Test
  void acquire_malformedExistingPayloadFailsClosedWithUnknownConflict() {
    String leaseKey = "ws:lease:tenant-1:user-1";
    try (var connection = nativeClient.connect()) {
      connection.sync().set(leaseKey, "malformed-payload", SetArgs.Builder.px(300_000));
    }

    AcquireResult result =
        store.acquire(
            "tenant-1",
            "user-1",
            new ConnectionInfo("candidate-session", "instance-x", Instant.now()),
            Duration.ofMinutes(5));

    assertThat(result.status()).isEqualTo(AcquireStatus.ALREADY_EXISTS);
    assertThat(result.existingConnection()).isNull();
    assertThat(store.get("tenant-1", "user-1")).isEmpty();
  }

  private void flushDb() {
    try (var connection = nativeClient.connect()) {
      connection.sync().flushdb();
    }
  }
}
