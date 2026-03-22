package com.catnib.poc.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.realtime.infrastructure.WebSocketConnectionRegistry;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.AcquireResult;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.AcquireStatus;
import com.catnib.poc.realtime.infrastructure.connection.RedisConnectionLeaseStore;
import com.catnib.poc.realtime.infrastructure.connection.WebSocketLeaseProperties;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import java.time.Duration;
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

/** Verifies atomic connection registration under concurrent multi-instance CONNECT attempts. */
@Testcontainers
@DisplayName("WebSocketAtomicRegistrationConcurrency")
@SuppressWarnings({"NullAway.Init", "resource"})
class WebSocketAtomicRegistrationConcurrencyTest {

  private static final int REDIS_PORT = 6379;

  @Container
  private static final GenericContainer<?> redisContainer =
      new GenericContainer<>(DockerImageName.parse("redis:8.4.0")).withExposedPorts(REDIS_PORT);

  private static LettuceConnectionFactory connectionFactory;
  private static StringRedisTemplate redisTemplate;
  private static RedisClient nativeClient;

  private RedisConnectionLeaseStore leaseStoreA;
  private RedisConnectionLeaseStore leaseStoreB;
  private WebSocketConnectionRegistry registryA;
  private WebSocketConnectionRegistry registryB;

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
    WebSocketLeaseProperties leaseProperties = new WebSocketLeaseProperties();
    leaseProperties.setTtl(Duration.ofMinutes(5));
    leaseProperties.setEnforceActiveSession(true);

    leaseStoreA = new RedisConnectionLeaseStore(redisTemplate);
    leaseStoreB = new RedisConnectionLeaseStore(redisTemplate);
    registryA =
        new WebSocketConnectionRegistry(leaseStoreA, leaseProperties, "realtime-hub", "node-a");
    registryB =
        new WebSocketConnectionRegistry(leaseStoreB, leaseProperties, "realtime-hub", "node-b");
  }

  @Test
  void parallelConnectsAcrossInstances_haveSingleLeaseWinner() throws Exception {
    int attempts = 24;
    ExecutorService executor = Executors.newFixedThreadPool(attempts);
    try {
      CountDownLatch ready = new CountDownLatch(attempts);
      CountDownLatch start = new CountDownLatch(1);
      List<Future<AttemptResult>> futures = new ArrayList<>();

      for (int i = 0; i < attempts; i++) {
        int idx = i;
        futures.add(
            executor.submit(
                () -> {
                  String sessionId = "session-" + idx;
                  WebSocketConnectionRegistry registry = idx % 2 == 0 ? registryA : registryB;
                  ready.countDown();
                  start.await(5, TimeUnit.SECONDS);
                  AcquireResult result =
                      registry.tryAcquireConnection("tenant-1", "user-1", sessionId);
                  return new AttemptResult(sessionId, result.status());
                }));
      }

      assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
      start.countDown();

      List<String> winners = new ArrayList<>();
      for (Future<AttemptResult> future : futures) {
        AttemptResult result = future.get(5, TimeUnit.SECONDS);
        if (result.status() == AcquireStatus.ACQUIRED) {
          winners.add(result.sessionId());
        }
      }

      assertThat(winners).hasSize(1);
      String winner = winners.get(0);
      assertThat(registryA.getActiveConnection("tenant-1", "user-1"))
          .isPresent()
          .get()
          .extracting(info -> info.sessionId())
          .isEqualTo(winner);
      assertThat(registryB.getActiveConnection("tenant-1", "user-1"))
          .isPresent()
          .get()
          .extracting(info -> info.sessionId())
          .isEqualTo(winner);
    } finally {
      executor.shutdownNow();
    }
  }

  private void flushDb() {
    try (var connection = nativeClient.connect()) {
      connection.sync().flushdb();
    }
  }

  private record AttemptResult(String sessionId, AcquireStatus status) {}
}
