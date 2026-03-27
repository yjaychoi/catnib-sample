package com.catnib.poc.platform.cache.redis;

import com.catnib.poc.platform.cache.exception.CacheSerializationException;
import com.catnib.poc.platform.cache.model.CacheTag;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/** Redis-backed region/tag version state for cache invalidation. */
public final class RedisTagVersionStore {

  private static final DefaultRedisScript<Long> INCREMENT_WITH_TTL =
      new DefaultRedisScript<>(
          """
          local next = redis.call('INCR', KEYS[1])
          redis.call('PEXPIRE', KEYS[1], ARGV[1])
          return next
          """,
          Long.class);

  private final StringRedisTemplate redisTemplate;
  private final String metadataPrefix;
  private final Duration metadataTtl;

  public RedisTagVersionStore(
      StringRedisTemplate redisTemplate, String metadataPrefix, Duration metadataTtl) {
    this.redisTemplate = redisTemplate;
    this.metadataPrefix = metadataPrefix;
    this.metadataTtl = metadataTtl;
  }

  public long currentRegionVersion() {
    return readVersion(regionVersionKey());
  }

  public Map<String, Long> currentTagVersions(Collection<String> tagValues) {
    if (tagValues.isEmpty()) {
      return Map.of();
    }
    List<String> orderedTags = new ArrayList<>(tagValues);
    List<String> keys = orderedTags.stream().map(this::tagVersionKey).toList();
    List<String> versions =
        RedisCommandSupport.execute(
            "MGET cache tag versions", () -> redisTemplate.opsForValue().multiGet(keys));
    if (versions == null) {
      return Map.of();
    }
    Map<String, Long> results = new HashMap<>();
    for (int i = 0; i < orderedTags.size(); i++) {
      String version = versions.get(i);
      if (version != null) {
        results.put(orderedTags.get(i), parseVersion(version, keys.get(i)));
      }
    }
    return results;
  }

  public long bumpRegionVersion() {
    return bumpVersion(regionVersionKey());
  }

  public long bumpTagVersion(CacheTag tag) {
    return bumpVersion(tagVersionKey(tag.value()));
  }

  private long readVersion(String key) {
    String value =
        RedisCommandSupport.execute(
            "GET cache version", () -> redisTemplate.opsForValue().get(key));
    if (value == null) {
      return 0L;
    }
    return parseVersion(value, key);
  }

  private long bumpVersion(String key) {
    Long next =
        RedisCommandSupport.execute(
            "INCR cache version",
            () ->
                redisTemplate.execute(
                    INCREMENT_WITH_TTL, List.of(key), String.valueOf(metadataTtl.toMillis())));
    return next == null ? 0L : next;
  }

  private long parseVersion(String value, String key) {
    try {
      return Long.parseLong(value);
    } catch (NumberFormatException e) {
      throw new CacheSerializationException(
          "Failed to parse Redis cache version for key '" + key + "'", e);
    }
  }

  private String regionVersionKey() {
    return metadataPrefix + ":region";
  }

  private String tagVersionKey(String tagValue) {
    return metadataPrefix + ":tag:" + tagValue;
  }
}
