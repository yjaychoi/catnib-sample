package com.catnib.poc.platform.cache.redis;

import com.catnib.poc.platform.cache.CacheRegion;
import com.catnib.poc.platform.cache.CacheRegionDefinition;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.UUID;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

@SuppressWarnings({"resource", "NullAway.Init"})
abstract class AbstractRedisCacheRegionTest {

  private static final int REDIS_PORT = 6379;

  private static final GenericContainer<?> redisContainer =
      new GenericContainer<>(DockerImageName.parse("redis:8.4.0")).withExposedPorts(REDIS_PORT);

  private static ObjectMapper objectMapper;
  private static RedisClient nativeClient;

  static void setUpRedis() {
    if (nativeClient != null) {
      return;
    }
    if (!redisContainer.isRunning()) {
      redisContainer.start();
    }
    objectMapper = JsonMapper.builder().findAndAddModules().build();
    nativeClient =
        RedisClient.create(
            RedisURI.create(redisContainer.getHost(), redisContainer.getMappedPort(REDIS_PORT)));
  }

  private static void flushDb() {
    try (var connection = nativeClient.connect()) {
      connection.sync().flushdb();
    }
  }

  protected <V> RegionHandle<V> createRegion(
      TypeReference<V> typeReference, Duration defaultTtl, Duration maxEntryTtl) {
    ensureRedisReady();
    flushDb();
    String regionId = "test-" + UUID.randomUUID();
    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    LettuceConnectionFactory connectionFactory =
        new LettuceConnectionFactory(
            redisContainer.getHost(), redisContainer.getMappedPort(REDIS_PORT));
    connectionFactory.afterPropertiesSet();
    connectionFactory.start();
    StringRedisTemplate redisTemplate = new StringRedisTemplate(connectionFactory);
    redisTemplate.afterPropertiesSet();
    RedisCacheRegionFactory factory =
        new RedisCacheRegionFactory(redisTemplate, objectMapper, meterRegistry);
    CacheRegion<V> region =
        factory.createRegion(
            new CacheRegionDefinition<>(regionId, typeReference, defaultTtl, maxEntryTtl));
    return new RegionHandle<>(regionId, region, meterRegistry);
  }

  protected long ttlSeconds(String key) {
    ensureRedisReady();
    try (var connection = nativeClient.connect()) {
      return connection.sync().ttl(key);
    }
  }

  protected String entryKey(String regionId, String key) {
    return "cache:v3:" + regionId + ":entry:" + key;
  }

  protected String tagVersionKey(String regionId, String tagValue) {
    return "cache:v3:" + regionId + ":meta:tag:" + tagValue;
  }

  protected String redisHost() {
    ensureRedisReady();
    return redisContainer.getHost();
  }

  protected int redisPort() {
    ensureRedisReady();
    return redisContainer.getMappedPort(REDIS_PORT);
  }

  protected record RegionHandle<V>(
      String regionId, CacheRegion<V> region, SimpleMeterRegistry meterRegistry) {}

  private static void ensureRedisReady() {
    if (nativeClient == null) {
      setUpRedis();
    }
  }
}
