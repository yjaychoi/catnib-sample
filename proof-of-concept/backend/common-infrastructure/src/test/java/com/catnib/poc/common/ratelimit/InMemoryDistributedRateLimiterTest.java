package com.catnib.poc.common.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link InMemoryDistributedRateLimiter}. */
class InMemoryDistributedRateLimiterTest {

  private InMemoryDistributedRateLimiter limiter;

  @BeforeEach
  void setUp() {
    RateLimitProperties properties = new RateLimitProperties();

    RateLimitProperties.Bucket apiBucket = new RateLimitProperties.Bucket();
    apiBucket.setRefillPerSecond(1);
    apiBucket.setBurst(2);
    properties.setApi(apiBucket);

    RateLimitProperties.Bucket handshakeBucket = new RateLimitProperties.Bucket();
    handshakeBucket.setRefillPerSecond(1);
    handshakeBucket.setBurst(1);
    properties.setWebsocketHandshake(handshakeBucket);

    RateLimitProperties.Bucket fallbackBucket = new RateLimitProperties.Bucket();
    fallbackBucket.setRefillPerSecond(1);
    fallbackBucket.setBurst(1);
    properties.setWebsocketHandshakeIp(fallbackBucket);

    limiter = new InMemoryDistributedRateLimiter(properties);
  }

  @Test
  void allowsWithinBurstAndDeniesAfterExhaustion() {
    RateLimitKey key =
        RateLimitKey.forUser(RateLimitScopes.API, "tenant-1", "user-1", "GET:/api/projects");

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
  void rateLimitsAreIsolatedByIdentity() {
    RateLimitKey userA =
        RateLimitKey.forUser(RateLimitScopes.API, "tenant-1", "user-a", "GET:/api/projects");
    RateLimitKey userB =
        RateLimitKey.forUser(RateLimitScopes.API, "tenant-1", "user-b", "GET:/api/projects");

    limiter.tryConsume(userA, 1);
    limiter.tryConsume(userA, 1);
    RateLimitDecision deniedA = limiter.tryConsume(userA, 1);
    RateLimitDecision allowedB = limiter.tryConsume(userB, 1);

    assertThat(deniedA.allowed()).isFalse();
    assertThat(allowedB.allowed()).isTrue();
  }

  @Test
  void authPendingIpScopeUsesFallbackIdentity() {
    RateLimitKey ipKey =
        RateLimitKey.forFallback(RateLimitScopes.WS_HANDSHAKE_IP, "203.0.113.10", "/ws");
    RateLimitDecision first = limiter.tryConsume(ipKey, 1);
    RateLimitDecision second = limiter.tryConsume(ipKey, 1);

    assertThat(first.allowed()).isTrue();
    assertThat(second.allowed()).isFalse();
  }
}
