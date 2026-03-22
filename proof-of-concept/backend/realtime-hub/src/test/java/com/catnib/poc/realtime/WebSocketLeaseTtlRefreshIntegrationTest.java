package com.catnib.poc.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.realtime.infrastructure.WebSocketConnectionRegistry;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.AcquireStatus;
import com.catnib.poc.realtime.infrastructure.connection.RedisConnectionLeaseStore;
import com.catnib.poc.realtime.infrastructure.connection.WebSocketLeaseProperties;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import java.time.Duration;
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

/** Verifies lease TTL refresh keeps active sessions alive and stale leases eventually expire. */
@Testcontainers
@DisplayName("WebSocketLeaseTtlRefreshIntegration")
@SuppressWarnings({"NullAway.Init", "resource"})
class WebSocketLeaseTtlRefreshIntegrationTest {

  private static final int REDIS_PORT = 6379;

  @Container
  private static final GenericContainer<?> redisContainer =
      new GenericContainer<>(DockerImageName.parse("redis:8.4.0")).withExposedPorts(REDIS_PORT);

  private static LettuceConnectionFactory connectionFactory;
  private static StringRedisTemplate redisTemplate;
  private static RedisClient nativeClient;

  private RedisConnectionLeaseStore leaseStore;
  private WebSocketConnectionRegistry registry;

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
    leaseProperties.setTtl(Duration.ofMillis(500));
    leaseProperties.setEnforceActiveSession(true);
    leaseStore = new RedisConnectionLeaseStore(redisTemplate);
    registry =
        new WebSocketConnectionRegistry(leaseStore, leaseProperties, "realtime-hub", "node-a");
  }

  @Test
  void activeSessionStaysAliveWhenRefreshedAndEventuallyExpiresWithoutRefresh() throws Exception {
    var first = registry.tryAcquireConnection("tenant-1", "user-1", "session-a");
    assertThat(first.status()).isEqualTo(AcquireStatus.ACQUIRED);

    Thread.sleep(300);
    assertThat(registry.refreshLease("tenant-1", "user-1", "session-a")).isTrue();

    Thread.sleep(300);
    assertThat(registry.isActiveSession("tenant-1", "user-1", "session-a")).isTrue();

    var duplicateWhileActive = registry.tryAcquireConnection("tenant-1", "user-1", "session-b");
    assertThat(duplicateWhileActive.status()).isEqualTo(AcquireStatus.ALREADY_EXISTS);

    Thread.sleep(650);
    assertThat(registry.isActiveSession("tenant-1", "user-1", "session-a")).isFalse();

    var secondAfterExpiry = registry.tryAcquireConnection("tenant-1", "user-1", "session-b");
    assertThat(secondAfterExpiry.status()).isEqualTo(AcquireStatus.ACQUIRED);
  }

  private void flushDb() {
    try (var connection = nativeClient.connect()) {
      connection.sync().flushdb();
    }
  }
}
