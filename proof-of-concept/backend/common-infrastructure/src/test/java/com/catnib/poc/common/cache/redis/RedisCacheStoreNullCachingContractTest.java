package com.catnib.poc.common.cache.redis;

import com.catnib.poc.common.cache.CacheStore;
import com.catnib.poc.common.cache.CacheStoreNullCachingContractTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@Testcontainers
@SuppressWarnings("resource")
class RedisCacheStoreNullCachingContractTest extends CacheStoreNullCachingContractTest {

  private static final int REDIS_PORT = 6379;

  @Container
  private static final GenericContainer<?> redisContainer =
      new GenericContainer<>(DockerImageName.parse("redis:8.4.0")).withExposedPorts(REDIS_PORT);

  private static LettuceConnectionFactory connectionFactory;
  private static RedisClient nativeClient;

  @BeforeAll
  static void setUpContainer() {
    connectionFactory =
        new LettuceConnectionFactory(
            redisContainer.getHost(), redisContainer.getMappedPort(REDIS_PORT));
    connectionFactory.afterPropertiesSet();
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

  @Override
  protected CacheStore<Object> createStore() {
    return new RedisCacheStore(
        connectionFactory,
        new ObjectMapper(),
        RedisCacheProperties.withDefaultPrefixInvalidation(
            java.time.Duration.ofHours(1), 0, java.time.Duration.ofSeconds(5)));
  }

  @Override
  protected void clearStore(CacheStore<Object> cacheStore) {
    try (var connection = nativeClient.connect()) {
      connection.sync().flushdb();
    }
  }

  @Override
  protected void destroyStore(CacheStore<Object> cacheStore) {
    if (cacheStore instanceof RedisCacheStore redisCacheStore) {
      redisCacheStore.destroy();
    }
  }
}
