package com.catnib.poc.realtime.infrastructure.connection;

import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.AcquireResult;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.ConnectionInfo;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/** Redis implementation of atomic WebSocket connection leases. */
@Component
@Conditional(SaasCondition.class)
@ConditionalOnBean(StringRedisTemplate.class)
@Primary
public class RedisConnectionLeaseStore implements ConnectionLeaseStore {

  private static final Logger log = LoggerFactory.getLogger(RedisConnectionLeaseStore.class);

  private static final RedisScript<String> ACQUIRE_SCRIPT =
      RedisScript.of(
          """
          local set_result = redis.call('SET', KEYS[1], ARGV[1], 'NX', 'PX', tonumber(ARGV[2]))
          if set_result then
            return 'ACQUIRED'
          end

          local current = redis.call('GET', KEYS[1])
          if current == false then
            local retry_set = redis.call('SET', KEYS[1], ARGV[1], 'NX', 'PX', tonumber(ARGV[2]))
            if retry_set then
              return 'ACQUIRED'
            end
            current = redis.call('GET', KEYS[1])
            if current == false then
              return 'ALREADY_EXISTS_UNKNOWN'
            end
          end

          return 'ALREADY_EXISTS|' .. current
          """,
          String.class);

  private static final RedisScript<Long> REFRESH_IF_OWNER_SCRIPT =
      RedisScript.of(
          """
      local current = redis.call('GET', KEYS[1])
      if current == false then
        return 0
      end
      local session_id = ARGV[1]
      local delimiter = '|'
      local delimiter_pos = string.find(current, delimiter, 1, true)
      if delimiter_pos == nil then
        return 0
      end
      local owner = string.sub(current, 1, delimiter_pos - 1)
      if owner ~= session_id then
        return 0
      end
      redis.call('PEXPIRE', KEYS[1], tonumber(ARGV[2]))
      return 1
      """,
          Long.class);

  private static final RedisScript<Long> RELEASE_IF_OWNER_SCRIPT =
      RedisScript.of(
          """
      local current = redis.call('GET', KEYS[1])
      if current == false then
        return 0
      end
      local session_id = ARGV[1]
      local delimiter = '|'
      local delimiter_pos = string.find(current, delimiter, 1, true)
      if delimiter_pos == nil then
        return 0
      end
      local owner = string.sub(current, 1, delimiter_pos - 1)
      if owner ~= session_id then
        return 0
      end
      redis.call('DEL', KEYS[1])
      return 1
      """,
          Long.class);

  private static final String ACQUIRED_RESPONSE = "ACQUIRED";
  private static final String ALREADY_EXISTS_UNKNOWN_RESPONSE = "ALREADY_EXISTS_UNKNOWN";
  private static final String ALREADY_EXISTS_RESPONSE_PREFIX = "ALREADY_EXISTS|";

  private final StringRedisTemplate redisTemplate;

  public RedisConnectionLeaseStore(StringRedisTemplate redisTemplate) {
    this.redisTemplate = redisTemplate;
  }

  @Override
  public AcquireResult acquire(
      String tenantId, String userId, ConnectionInfo connectionInfo, Duration ttl) {
    String key = key(tenantId, userId);
    String value = encode(connectionInfo);
    String response =
        redisTemplate.execute(ACQUIRE_SCRIPT, List.of(key), value, Long.toString(ttl.toMillis()));
    return toAcquireResult(response);
  }

  @Override
  public boolean refreshIfOwner(String tenantId, String userId, String sessionId, Duration ttl) {
    Long response =
        redisTemplate.execute(
            REFRESH_IF_OWNER_SCRIPT,
            List.of(key(tenantId, userId)),
            sessionId,
            Long.toString(ttl.toMillis()));
    return response != null && response.longValue() == 1L;
  }

  @Override
  public boolean releaseIfOwner(String tenantId, String userId, String sessionId) {
    Long response =
        redisTemplate.execute(RELEASE_IF_OWNER_SCRIPT, List.of(key(tenantId, userId)), sessionId);
    return response != null && response.longValue() == 1L;
  }

  @Override
  public Optional<ConnectionInfo> get(String tenantId, String userId) {
    return decode(redisTemplate.opsForValue().get(key(tenantId, userId)));
  }

  private String key(String tenantId, String userId) {
    return "ws:lease:" + tenantId + ":" + userId;
  }

  private String encode(ConnectionInfo info) {
    return info.sessionId() + "|" + info.instanceId() + "|" + info.connectedAt().toEpochMilli();
  }

  private AcquireResult toAcquireResult(String response) {
    if (ACQUIRED_RESPONSE.equals(response)) {
      return AcquireResult.acquired();
    }
    if (ALREADY_EXISTS_UNKNOWN_RESPONSE.equals(response)) {
      return AcquireResult.alreadyExistsUnknown();
    }
    if (response != null && response.startsWith(ALREADY_EXISTS_RESPONSE_PREFIX)) {
      String rawExisting = response.substring(ALREADY_EXISTS_RESPONSE_PREFIX.length());
      return decode(rawExisting)
          .map(AcquireResult::alreadyExists)
          .orElseGet(AcquireResult::alreadyExistsUnknown);
    }

    log.warn("Unexpected lease acquire script response: {}", response);
    return AcquireResult.alreadyExistsUnknown();
  }

  private Optional<ConnectionInfo> decode(@org.jspecify.annotations.Nullable String raw) {
    if (raw == null || raw.isBlank()) {
      return Optional.empty();
    }
    String[] parts = raw.split("\\|", 3);
    if (parts.length != 3) {
      log.warn("Ignoring malformed lease payload: {}", raw);
      return Optional.empty();
    }
    try {
      return Optional.of(
          new ConnectionInfo(parts[0], parts[1], Instant.ofEpochMilli(Long.parseLong(parts[2]))));
    } catch (RuntimeException e) {
      log.warn("Ignoring malformed lease payload: {}", raw);
      return Optional.empty();
    }
  }
}
