package com.catnib.poc.common.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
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

/** Integration tests for {@link RedisDistributedRateLimiter}. */
@Testcontainers
@DisplayName("RedisDistributedRateLimiter")
@SuppressWarnings({"NullAway.Init", "resource"})
class RedisDistributedRateLimiterTest {

  private static final int REDIS_PORT = 6379;

  @Container
  private static final GenericContainer<?> redisContainer =
      new GenericContainer<>(DockerImageName.parse("redis:8.4.0")).withExposedPorts(REDIS_PORT);

  private static LettuceConnectionFactory connectionFactory;
  private static StringRedisTemplate redisTemplate;
  private static RedisClient nativeClient;

  private RedisDistributedRateLimiter limiter;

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
    limiter = new RedisDistributedRateLimiter(redisTemplate, testProperties());
  }

  @AfterEach
  void tearDown() {
    if (limiter != null) {
      limiter.destroy();
    }
  }

  @Test
  void allowsWithinBurstAndDeniesAfterExhaustion() {
    RateLimitKey key =
        RateLimitKey.forUser(RateLimitScopes.API, "tenant-a", "user-a", "GET:/api/projects");

    RateLimitDecision first = limiter.tryConsume(key, 1);
    RateLimitDecision second = limiter.tryConsume(key, 1);
    RateLimitDecision denied = limiter.tryConsume(key, 1);

    assertThat(first.allowed()).isTrue();
    assertThat(second.allowed()).isTrue();
    assertThat(denied.allowed()).isFalse();
    assertThat(denied.retryAfter()).isNotNull();
    assertThat(denied.retryAfter()).isGreaterThanOrEqualTo(Duration.ofMillis(1));
  }

  @Test
  void rateLimitsAreIsolatedByTenantAndUser() {
    RateLimitKey tenantAUserA =
        RateLimitKey.forUser(RateLimitScopes.API, "tenant-a", "user-a", "GET:/api/projects");
    RateLimitKey tenantAUserB =
        RateLimitKey.forUser(RateLimitScopes.API, "tenant-a", "user-b", "GET:/api/projects");
    RateLimitKey tenantBUserA =
        RateLimitKey.forUser(RateLimitScopes.API, "tenant-b", "user-a", "GET:/api/projects");

    limiter.tryConsume(tenantAUserA, 1);
    limiter.tryConsume(tenantAUserA, 1);
    RateLimitDecision deniedA = limiter.tryConsume(tenantAUserA, 1);
    RateLimitDecision allowedTenantAUserB = limiter.tryConsume(tenantAUserB, 1);
    RateLimitDecision allowedTenantBUserA = limiter.tryConsume(tenantBUserA, 1);

    assertThat(deniedA.allowed()).isFalse();
    assertThat(allowedTenantAUserB.allowed()).isTrue();
    assertThat(allowedTenantBUserA.allowed()).isTrue();
  }

  @Test
  void authPendingHandshakeIsKeyedByFallbackClientIp() {
    RateLimitKey ipKeyA =
        RateLimitKey.forFallback(RateLimitScopes.WS_HANDSHAKE_IP, "203.0.113.10", "/ws");
    RateLimitKey ipKeyB =
        RateLimitKey.forFallback(RateLimitScopes.WS_HANDSHAKE_IP, "203.0.113.11", "/ws");

    RateLimitDecision first = limiter.tryConsume(ipKeyA, 1);
    RateLimitDecision denied = limiter.tryConsume(ipKeyA, 1);
    RateLimitDecision otherIpAllowed = limiter.tryConsume(ipKeyB, 1);

    assertThat(first.allowed()).isTrue();
    assertThat(denied.allowed()).isFalse();
    assertThat(denied.retryAfter()).isNotNull();
    assertThat(otherIpAllowed.allowed()).isTrue();
  }

  @Test
  void newRealtimeScopesUseIndependentBuckets() {
    RateLimitKey sendKey =
        RateLimitKey.forUser(
            RateLimitScopes.WS_SEND, "tenant-a", "user-a", "send-route:PROJECT_COMMAND");
    RateLimitKey handshakeFailureKey =
        RateLimitKey.forFallback(RateLimitScopes.WS_HANDSHAKE_AUTH_FAILURE, "203.0.113.10", "/ws");
    RateLimitKey connectFailureKey =
        RateLimitKey.forFallback(
            RateLimitScopes.WS_CONNECT_AUTH_FAILURE, "203.0.113.10", "connect-auth");

    assertThat(limiter.tryConsume(sendKey, 1).allowed()).isTrue();
    assertThat(limiter.tryConsume(handshakeFailureKey, 1).allowed()).isTrue();
    assertThat(limiter.tryConsume(connectFailureKey, 1).allowed()).isTrue();

    assertThat(limiter.tryConsume(sendKey, 1).allowed()).isFalse();
    assertThat(limiter.tryConsume(handshakeFailureKey, 1).allowed()).isFalse();
    assertThat(limiter.tryConsume(connectFailureKey, 1).allowed()).isFalse();
  }

  @Test
  void constructorDoesNotRequireImmediateRedisSocketConnect() {
    LettuceConnectionFactory unreachableFactory = new LettuceConnectionFactory("127.0.0.1", 6399);
    unreachableFactory.afterPropertiesSet();
    try {
      StringRedisTemplate unreachableTemplate = new StringRedisTemplate(unreachableFactory);
      unreachableTemplate.afterPropertiesSet();
      RedisDistributedRateLimiter unreachableLimiter =
          new RedisDistributedRateLimiter(unreachableTemplate, testProperties());
      assertThat(unreachableLimiter).isNotNull();
    } finally {
      unreachableFactory.destroy();
    }
  }

  @Test
  void backendFailureRemainsFailOpenAfterConnectionBoundaryRefactor() {
    LettuceConnectionFactory unreachableFactory = new LettuceConnectionFactory("127.0.0.1", 6399);
    unreachableFactory.afterPropertiesSet();
    try {
      StringRedisTemplate unreachableTemplate = new StringRedisTemplate(unreachableFactory);
      unreachableTemplate.afterPropertiesSet();
      RedisDistributedRateLimiter unreachableLimiter =
          new RedisDistributedRateLimiter(unreachableTemplate, testProperties());
      RateLimitDecision decision =
          unreachableLimiter.tryConsume(
              RateLimitKey.forUser(RateLimitScopes.API, "tenant", "user", "GET"), 1);
      assertThat(decision.allowed()).isTrue();
      assertThat(decision.reason()).isEqualTo("BACKEND_FAILURE_FAIL_OPEN");
    } finally {
      unreachableFactory.destroy();
    }
  }

  private void flushDb() {
    try (var connection = nativeClient.connect()) {
      connection.sync().flushdb();
    }
  }

  private RateLimitProperties testProperties() {
    RateLimitProperties properties = new RateLimitProperties();

    RateLimitProperties.Bucket api = new RateLimitProperties.Bucket();
    api.setRefillPerSecond(1);
    api.setBurst(2);
    properties.setApi(api);

    RateLimitProperties.Bucket handshake = new RateLimitProperties.Bucket();
    handshake.setRefillPerSecond(1);
    handshake.setBurst(2);
    properties.setWebsocketHandshake(handshake);

    RateLimitProperties.Bucket handshakeIp = new RateLimitProperties.Bucket();
    handshakeIp.setRefillPerSecond(1);
    handshakeIp.setBurst(1);
    properties.setWebsocketHandshakeIp(handshakeIp);

    RateLimitProperties.Bucket connect = new RateLimitProperties.Bucket();
    connect.setRefillPerSecond(2);
    connect.setBurst(2);
    properties.setWebsocketConnect(connect);

    RateLimitProperties.Bucket handshakeAuthFailure = new RateLimitProperties.Bucket();
    handshakeAuthFailure.setRefillPerSecond(1);
    handshakeAuthFailure.setBurst(1);
    properties.setWebsocketHandshakeAuthFailure(handshakeAuthFailure);

    RateLimitProperties.Bucket connectAuthFailure = new RateLimitProperties.Bucket();
    connectAuthFailure.setRefillPerSecond(1);
    connectAuthFailure.setBurst(1);
    properties.setWebsocketConnectAuthFailure(connectAuthFailure);

    RateLimitProperties.Bucket subscribe = new RateLimitProperties.Bucket();
    subscribe.setRefillPerSecond(3);
    subscribe.setBurst(3);
    properties.setWebsocketSubscribe(subscribe);

    RateLimitProperties.Bucket send = new RateLimitProperties.Bucket();
    send.setRefillPerSecond(1);
    send.setBurst(1);
    properties.setWebsocketSend(send);

    return properties;
  }
}
