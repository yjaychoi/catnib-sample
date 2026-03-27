package com.catnib.poc.platform.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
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
        RateLimitKey.forUser(RateLimitScope.API, "tenant-1", "user-1", "GET:/api/projects");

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
        RateLimitKey.forUser(RateLimitScope.API, "tenant-1", "user-a", "GET:/api/projects");
    RateLimitKey userB =
        RateLimitKey.forUser(RateLimitScope.API, "tenant-1", "user-b", "GET:/api/projects");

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
        RateLimitKey.forFallback(RateLimitScope.WS_HANDSHAKE_IP, "203.0.113.10", "/ws");
    RateLimitDecision first = limiter.tryConsume(ipKey, 1);
    RateLimitDecision second = limiter.tryConsume(ipKey, 1);

    assertThat(first.allowed()).isTrue();
    assertThat(second.allowed()).isFalse();
  }

  @Test
  void newRealtimeScopesUseIndependentBuckets() {
    RateLimitProperties.Bucket sendBucket = new RateLimitProperties.Bucket();
    sendBucket.setRefillPerSecond(1);
    sendBucket.setBurst(1);
    RateLimitProperties.Bucket handshakeFailureBucket = new RateLimitProperties.Bucket();
    handshakeFailureBucket.setRefillPerSecond(1);
    handshakeFailureBucket.setBurst(1);
    RateLimitProperties.Bucket connectFailureBucket = new RateLimitProperties.Bucket();
    connectFailureBucket.setRefillPerSecond(1);
    connectFailureBucket.setBurst(1);

    RateLimitProperties properties = new RateLimitProperties();
    properties.setWebsocketSend(sendBucket);
    properties.setWebsocketHandshakeAuthFailure(handshakeFailureBucket);
    properties.setWebsocketConnectAuthFailure(connectFailureBucket);
    limiter = new InMemoryDistributedRateLimiter(properties);

    RateLimitDecision sendAllowed =
        limiter.tryConsume(
            RateLimitKey.forUser(
                RateLimitScope.WS_SEND, "tenant-1", "user-1", "send-route:PROJECT_COMMAND"),
            1);
    RateLimitDecision handshakeFailureAllowed =
        limiter.tryConsume(
            RateLimitKey.forFallback(
                RateLimitScope.WS_HANDSHAKE_AUTH_FAILURE, "203.0.113.10", "/ws"),
            1);
    RateLimitDecision connectFailureAllowed =
        limiter.tryConsume(
            RateLimitKey.forFallback(
                RateLimitScope.WS_CONNECT_AUTH_FAILURE, "203.0.113.10", "connect-auth"),
            1);

    assertThat(sendAllowed.allowed()).isTrue();
    assertThat(handshakeFailureAllowed.allowed()).isTrue();
    assertThat(connectFailureAllowed.allowed()).isTrue();
    assertThat(
            limiter
                .tryConsume(
                    RateLimitKey.forUser(
                        RateLimitScope.WS_SEND, "tenant-1", "user-1", "send-route:PROJECT_COMMAND"),
                    1)
                .allowed())
        .isFalse();
    assertThat(
            limiter
                .tryConsume(
                    RateLimitKey.forFallback(
                        RateLimitScope.WS_HANDSHAKE_AUTH_FAILURE, "203.0.113.10", "/ws"),
                    1)
                .allowed())
        .isFalse();
    assertThat(
            limiter
                .tryConsume(
                    RateLimitKey.forFallback(
                        RateLimitScope.WS_CONNECT_AUTH_FAILURE, "203.0.113.10", "connect-auth"),
                    1)
                .allowed())
        .isFalse();
  }

  @Test
  void cleanupExpiredEntries_removesStaleBucketsWithoutKeyReuse() {
    RateLimitKey key =
        RateLimitKey.forUser(RateLimitScope.API, "tenant-1", "user-1", "GET:/api/projects");

    limiter.tryConsume(key, 1);

    assertThat(limiter.stateCount()).isEqualTo(1);
    assertThat(limiter.cleanupExpiredEntries(Instant.now().plusSeconds(10))).isEqualTo(1);
    assertThat(limiter.stateCount()).isZero();
  }
}
