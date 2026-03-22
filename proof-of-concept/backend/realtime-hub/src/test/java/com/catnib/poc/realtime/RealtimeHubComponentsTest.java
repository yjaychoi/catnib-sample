package com.catnib.poc.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.catnib.poc.common.ratelimit.DistributedRateLimiter;
import com.catnib.poc.common.ratelimit.RateLimitDecision;
import com.catnib.poc.common.security.DesktopSecurityFilter;
import com.catnib.poc.realtime.dto.TranslationUnitCreatedMessage;
import com.catnib.poc.realtime.security.RealtimeRouteRegistry;
import com.catnib.poc.realtime.security.TopicType;
import com.catnib.poc.realtime.security.WebSocketHandshakeInterceptor;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * Basic tests for realtime-hub components that don't require Spring context.
 *
 * <p>The full WebSocket integration tests require the desktop-bundle context due to database and
 * event bus dependencies. See EventFanOutIntegrationTest in desktop-bundle for end-to-end tests.
 */
class RealtimeHubComponentsTest {

  @Test
  void handshakeInterceptorInstantiates() {
    DistributedRateLimiter distributedRateLimiter = mock(DistributedRateLimiter.class);
    when(distributedRateLimiter.tryConsume(any(), anyInt()))
        .thenReturn(RateLimitDecision.allow(100));
    WebSocketHandshakeInterceptor interceptor =
        new WebSocketHandshakeInterceptor(
            (DesktopSecurityFilter) null,
            (JwtDecoder) null,
            distributedRateLimiter,
            false,
            "catnib_auth");
    assertThat(interceptor).isNotNull();
  }

  @Test
  void translationUnitCreatedMessageCreation() {
    var message =
        new TranslationUnitCreatedMessage(
            Instant.now(),
            "tm-123",
            "tu-456",
            "en",
            "Hello world",
            List.of(new TranslationUnitCreatedMessage.Variant("de", "Hallo Welt")));

    assertThat(message.tmId()).isEqualTo("tm-123");
    assertThat(message.tuId()).isEqualTo("tu-456");
    assertThat(message.sourceLang()).isEqualTo("en");
    assertThat(message.sourceSeg()).isEqualTo("Hello world");
    assertThat(message.variants()).hasSize(1);
    assertThat(message.variants().get(0).targetLang()).isEqualTo("de");
  }

  @Test
  void routeRegistryMatchesValidTopics() {
    RealtimeRouteRegistry routeRegistry = new RealtimeRouteRegistry();

    var tmTopic =
        routeRegistry.match(
            org.springframework.messaging.simp.stomp.StompCommand.SUBSCRIBE,
            "/topic/tm/00000000-0000-0000-0000-000000000001");
    assertThat(tmTopic).isPresent();
    assertThat(tmTopic.get().topicType()).isEqualTo(TopicType.TRANSLATION_MEMORY);
    assertThat(tmTopic.get().resourceId()).isEqualTo("00000000-0000-0000-0000-000000000001");

    var docTopic =
        routeRegistry.match(
            org.springframework.messaging.simp.stomp.StompCommand.SUBSCRIBE,
            "/topic/document/00000000-0000-0000-0000-000000000002");
    assertThat(docTopic).isPresent();
    assertThat(docTopic.get().topicType()).isEqualTo(TopicType.DOCUMENT);
    assertThat(docTopic.get().resourceId()).isEqualTo("00000000-0000-0000-0000-000000000002");
  }

  @Test
  void routeRegistryReturnsEmptyForInvalidTopics() {
    RealtimeRouteRegistry routeRegistry = new RealtimeRouteRegistry();

    assertThat(
            routeRegistry.match(
                org.springframework.messaging.simp.stomp.StompCommand.SUBSCRIBE, "/unknown/path"))
        .isEmpty();
    assertThat(
            routeRegistry.match(
                org.springframework.messaging.simp.stomp.StompCommand.SUBSCRIBE,
                "/topic/invalid/123"))
        .isEmpty();
    assertThat(
            routeRegistry.match(
                org.springframework.messaging.simp.stomp.StompCommand.SUBSCRIBE, "/topic/tm/"))
        .isEmpty();
  }
}
