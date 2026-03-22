package com.catnib.poc.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.realtime.infrastructure.WebSocketConnectionRegistry;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.AcquireStatus;
import com.catnib.poc.realtime.infrastructure.connection.RedisConnectionLeaseStore;
import com.catnib.poc.realtime.infrastructure.connection.WebSocketLeaseProperties;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import java.time.Duration;
import java.util.Objects;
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

/** Verifies duplicate WebSocket session rejection with shared Redis lease state. */
@Testcontainers
@DisplayName("WebSocketDuplicateConnectionIntegration")
@SuppressWarnings({"NullAway.Init", "resource"})
class WebSocketDuplicateConnectionIntegrationTest {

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
  void secondSessionForSameTenantUserIsRejectedAndFirstSessionRemainsOwner() {
    var first = registryA.tryAcquireConnection("tenant-1", "user-1", "session-a");
    var duplicate = registryB.tryAcquireConnection("tenant-1", "user-1", "session-b");

    assertThat(first.status()).isEqualTo(AcquireStatus.ACQUIRED);
    assertThat(duplicate.status()).isEqualTo(AcquireStatus.ALREADY_EXISTS);
    assertThat(duplicate.existingConnection()).isNotNull();
    assertThat(Objects.requireNonNull(duplicate.existingConnection()).sessionId())
        .isEqualTo("session-a");

    assertThat(registryA.isActiveSession("tenant-1", "user-1", "session-a")).isTrue();
    assertThat(registryA.isActiveSession("tenant-1", "user-1", "session-b")).isFalse();
    assertThat(registryB.isActiveSession("tenant-1", "user-1", "session-b")).isFalse();
  }

  private void flushDb() {
    try (var connection = nativeClient.connect()) {
      connection.sync().flushdb();
    }
  }
}
