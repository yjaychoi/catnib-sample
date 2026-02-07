package com.catnib.poc.realtime.infrastructure.connection;

import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.AcquireResult;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.ConnectionInfo;
import io.lettuce.core.RedisClient;
import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.SetArgs;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.stereotype.Component;

/** Redis implementation of atomic WebSocket connection leases. */
@Component
@Conditional(SaasCondition.class)
@ConditionalOnBean(LettuceConnectionFactory.class)
@Primary
public class RedisConnectionLeaseStore implements ConnectionLeaseStore, DisposableBean {

  private static final Logger log = LoggerFactory.getLogger(RedisConnectionLeaseStore.class);

  private static final String REFRESH_IF_OWNER_SCRIPT =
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
      """;

  private static final String RELEASE_IF_OWNER_SCRIPT =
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
      """;

  private final StatefulRedisConnection<String, String> connection;

  public RedisConnectionLeaseStore(LettuceConnectionFactory connectionFactory) {
    Object nativeClient = connectionFactory.getNativeClient();
    if (nativeClient == null) {
      throw new IllegalStateException("LettuceConnectionFactory returned null native client");
    }
    this.connection = ((RedisClient) nativeClient).connect();
  }

  @Override
  public AcquireResult acquire(
      String tenantId, String userId, ConnectionInfo connectionInfo, Duration ttl) {
    String key = key(tenantId, userId);
    String value = encode(connectionInfo);
    String result = sync().set(key, value, SetArgs.Builder.nx().px(ttl.toMillis()));
    if ("OK".equals(result)) {
      return AcquireResult.acquired();
    }

    Optional<ConnectionInfo> existing = decode(sync().get(key));
    return existing.map(AcquireResult::alreadyExists).orElseGet(AcquireResult::acquired);
  }

  @Override
  public boolean refreshIfOwner(String tenantId, String userId, String sessionId, Duration ttl) {
    Object response =
        sync()
            .eval(
                REFRESH_IF_OWNER_SCRIPT,
                ScriptOutputType.INTEGER,
                new String[] {key(tenantId, userId)},
                sessionId,
                Long.toString(ttl.toMillis()));
    return response instanceof Number number && number.longValue() == 1L;
  }

  @Override
  public boolean releaseIfOwner(String tenantId, String userId, String sessionId) {
    Object response =
        sync()
            .eval(
                RELEASE_IF_OWNER_SCRIPT,
                ScriptOutputType.INTEGER,
                new String[] {key(tenantId, userId)},
                sessionId);
    return response instanceof Number number && number.longValue() == 1L;
  }

  @Override
  public Optional<ConnectionInfo> get(String tenantId, String userId) {
    return decode(sync().get(key(tenantId, userId)));
  }

  @Override
  public void destroy() {
    if (connection.isOpen()) {
      connection.close();
    }
  }

  private RedisCommands<String, String> sync() {
    return connection.sync();
  }

  private String key(String tenantId, String userId) {
    return "ws:lease:" + tenantId + ":" + userId;
  }

  private String encode(ConnectionInfo info) {
    return info.sessionId() + "|" + info.instanceId() + "|" + info.connectedAt().toEpochMilli();
  }

  private Optional<ConnectionInfo> decode(String raw) {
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
