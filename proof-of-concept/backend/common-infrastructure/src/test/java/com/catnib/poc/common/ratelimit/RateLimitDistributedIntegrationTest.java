package com.catnib.poc.common.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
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

/** Verifies distributed rate-limit behavior across multiple service instances. */
@Testcontainers
@DisplayName("RateLimitDistributedIntegration")
@SuppressWarnings({"NullAway.Init", "resource"})
class RateLimitDistributedIntegrationTest {

  private static final int REDIS_PORT = 6379;

  @Container
  private static final GenericContainer<?> redisContainer =
      new GenericContainer<>(DockerImageName.parse("redis:8.4.0")).withExposedPorts(REDIS_PORT);

  private static LettuceConnectionFactory connectionFactory;
  private static StringRedisTemplate redisTemplate;
  private static RedisClient nativeClient;

  private RedisDistributedRateLimiter instanceA;
  private RedisDistributedRateLimiter instanceB;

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
    RateLimitProperties properties = testProperties();
    instanceA = new RedisDistributedRateLimiter(redisTemplate, properties);
    instanceB = new RedisDistributedRateLimiter(redisTemplate, properties);
  }

  @AfterEach
  void tearDown() {
    if (instanceA != null) {
      instanceA.destroy();
    }
    if (instanceB != null) {
      instanceB.destroy();
    }
  }

  @Test
  void sharedRedisStateEnforcesSingleBudgetAcrossInstances() {
    RateLimitKey key =
        RateLimitKey.forUser(RateLimitScopes.API, "tenant-a", "user-a", "GET:/api/projects");

    assertThat(instanceA.tryConsume(key, 1).allowed()).isTrue();
    assertThat(instanceA.tryConsume(key, 1).allowed()).isTrue();
    assertThat(instanceB.tryConsume(key, 1).allowed()).isTrue();
    assertThat(instanceB.tryConsume(key, 1).allowed()).isFalse();
  }

  @Test
  void differentUsersRemainIsolatedAcrossInstances() {
    RateLimitKey userA =
        RateLimitKey.forUser(RateLimitScopes.API, "tenant-a", "user-a", "GET:/api/projects");
    RateLimitKey userB =
        RateLimitKey.forUser(RateLimitScopes.API, "tenant-a", "user-b", "GET:/api/projects");

    instanceA.tryConsume(userA, 1);
    instanceA.tryConsume(userA, 1);
    instanceA.tryConsume(userA, 1);

    assertThat(instanceB.tryConsume(userA, 1).allowed()).isFalse();
    assertThat(instanceB.tryConsume(userB, 1).allowed()).isTrue();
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
    api.setBurst(3);
    properties.setApi(api);

    return properties;
  }
}
