package com.catnib.poc.common.ratelimit;

import com.catnib.poc.common.SaasCondition;
import com.google.common.base.Splitter;
import io.lettuce.core.RedisClient;
import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.stereotype.Component;

/** Redis-backed distributed token-bucket limiter. */
@Component
@Conditional(SaasCondition.class)
@ConditionalOnBean(LettuceConnectionFactory.class)
@ConditionalOnProperty(
    name = "catnib.ratelimit.redis.enabled",
    havingValue = "true",
    matchIfMissing = true)
@EnableConfigurationProperties(RateLimitProperties.class)
@Primary
public class RedisDistributedRateLimiter implements DistributedRateLimiter, DisposableBean {

  private static final Logger log = LoggerFactory.getLogger(RedisDistributedRateLimiter.class);

  private static final String TOKEN_BUCKET_SCRIPT =
      """
      local key = KEYS[1]
      local now_ms = tonumber(ARGV[1])
      local refill_per_sec = tonumber(ARGV[2])
      local burst = tonumber(ARGV[3])
      local cost = tonumber(ARGV[4])
      local ttl_ms = tonumber(ARGV[5])

      local state = redis.call('HMGET', key, 'tokens', 'updated_ms')
      local tokens = tonumber(state[1])
      local updated_ms = tonumber(state[2])

      if tokens == nil then
        tokens = burst
        updated_ms = now_ms
      end

      local elapsed_ms = math.max(0, now_ms - updated_ms)
      tokens = math.min(burst, tokens + (elapsed_ms / 1000.0) * refill_per_sec)

      local allowed = 0
      local retry_after_ms = 0
      if tokens >= cost then
        allowed = 1
        tokens = tokens - cost
      else
        local deficit = cost - tokens
        retry_after_ms = math.ceil((deficit / refill_per_sec) * 1000)
      end

      redis.call('HSET', key, 'tokens', tokens, 'updated_ms', now_ms)
      redis.call('PEXPIRE', key, ttl_ms)

      return tostring(allowed) .. ':' .. tostring(math.floor(tokens)) .. ':' .. tostring(retry_after_ms)
      """;

  private final StatefulRedisConnection<String, String> connection;
  private final RateLimitProperties properties;

  public RedisDistributedRateLimiter(
      LettuceConnectionFactory connectionFactory, RateLimitProperties properties) {
    this.properties = properties;

    Object nativeClient = connectionFactory.getNativeClient();
    if (nativeClient == null) {
      throw new IllegalStateException("LettuceConnectionFactory returned null native client");
    }
    this.connection = ((RedisClient) nativeClient).connect();
  }

  @Override
  public RateLimitDecision tryConsume(RateLimitKey key, int cost) {
    if (cost <= 0) {
      return RateLimitDecision.allow(Long.MAX_VALUE, "NO_COST");
    }

    RateLimitProperties.Bucket bucket = properties.bucketForScope(key.scope());
    if (bucket.getRefillPerSecond() <= 0 || bucket.getBurst() <= 0) {
      return RateLimitDecision.allow(Long.MAX_VALUE, "UNBOUNDED");
    }

    try {
      long nowMillis = Instant.now().toEpochMilli();
      Object raw =
          sync()
              .eval(
                  TOKEN_BUCKET_SCRIPT,
                  ScriptOutputType.VALUE,
                  new String[] {key.storageKey()},
                  Long.toString(nowMillis),
                  Integer.toString(bucket.getRefillPerSecond()),
                  Integer.toString(bucket.getBurst()),
                  Integer.toString(cost),
                  Long.toString(bucket.ttl().toMillis()));

      if (!(raw instanceof String response)) {
        log.warn("Unexpected rate-limit script response type: {}", raw);
        return RateLimitDecision.allow(Long.MAX_VALUE, "BACKEND_UNEXPECTED_RESPONSE");
      }

      var parts = Splitter.on(':').limit(3).splitToList(response);
      if (parts.size() != 3) {
        log.warn("Unexpected rate-limit script response value: {}", response);
        return RateLimitDecision.allow(Long.MAX_VALUE, "BACKEND_UNEXPECTED_VALUE");
      }

      boolean allowed = "1".equals(parts.get(0));
      long remaining = Long.parseLong(parts.get(1));
      long retryAfterMillis = Long.parseLong(parts.get(2));

      if (allowed) {
        return RateLimitDecision.allow(remaining);
      }
      return RateLimitDecision.deny(remaining, Duration.ofMillis(Math.max(1L, retryAfterMillis)));
    } catch (Exception e) {
      // Availability-first policy for limiter backend failures.
      log.warn(
          "Rate limiter backend failure for key {} (scope={}): {}",
          key.storageKey(),
          key.scope(),
          e.getMessage());
      return RateLimitDecision.allow(Long.MAX_VALUE, "BACKEND_FAILURE_FAIL_OPEN");
    }
  }

  private RedisCommands<String, String> sync() {
    return connection.sync();
  }

  @Override
  public void destroy() {
    if (connection.isOpen()) {
      connection.close();
    }
  }
}
