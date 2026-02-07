package com.catnib.poc.realtime.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.common.ratelimit.DistributedRateLimiter;
import com.catnib.poc.common.ratelimit.RateLimitDecision;
import com.catnib.poc.realtime.infrastructure.WebSocketConnectionRegistry;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.AcquireResult;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.ConnectionInfo;
import com.catnib.poc.realtime.infrastructure.session.WebSocketSessionHandleRegistry;
import com.catnib.poc.realtime.usecase.AuthzResult;
import com.catnib.poc.realtime.usecase.CheckResourceAccess;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.socket.CloseStatus;

/** Unit tests for {@link AuthorizationChannelInterceptor}. */
@SuppressWarnings("NullAway.Init")
class AuthorizationChannelInterceptorTest {

  private AuthorizationChannelInterceptor interceptor;
  private CheckResourceAccess checkResourceAccess;
  private WebSocketConnectionRegistry connectionRegistry;
  private WebSocketSessionHandleRegistry sessionHandleRegistry;
  private DistributedRateLimiter rateLimiter;
  private MessageChannel channel;
  private JwtDecoder jwtDecoder;

  @BeforeEach
  void setUp() {
    checkResourceAccess = mock(CheckResourceAccess.class);
    connectionRegistry = mock(WebSocketConnectionRegistry.class);
    sessionHandleRegistry = mock(WebSocketSessionHandleRegistry.class);
    rateLimiter = mock(DistributedRateLimiter.class);
    channel = mock(MessageChannel.class);
    jwtDecoder = mock(JwtDecoder.class);

    interceptor =
        new AuthorizationChannelInterceptor(
            checkResourceAccess, connectionRegistry, sessionHandleRegistry, rateLimiter);
    injectField("jwtDecoder", jwtDecoder);

    when(rateLimiter.tryConsume(any(), eq(1))).thenReturn(RateLimitDecision.allow(100));
    when(connectionRegistry.isActiveSessionEnforced()).thenReturn(true);
    when(connectionRegistry.refreshLease("tenant-456", "user-123", "session-123")).thenReturn(true);
    when(connectionRegistry.tryAcquireConnection("tenant-456", "user-123", "session-123"))
        .thenReturn(AcquireResult.acquired());
  }

  @Nested
  class PreSend {

    @Test
    void allowsNonSubscribeMessages() {
      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.DISCONNECT);
      accessor.setDestination("/topic/something");
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      assertThat(result).isSameAs(message);
    }

    @Test
    void sendRefreshesLeaseForActiveOwnerSession() {
      Map<String, Object> sessionAttrs = authenticatedSession();
      when(connectionRegistry.isActiveSession("tenant-456", "user-123", "session-123"))
          .thenReturn(true);
      when(connectionRegistry.refreshLease("tenant-456", "user-123", "session-123"))
          .thenReturn(true);

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
      accessor.setSessionId("session-123");
      accessor.setSessionAttributes(sessionAttrs);
      accessor.setDestination("/app/ping");
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      assertThat(result).isSameAs(message);
      verify(connectionRegistry).refreshLease("tenant-456", "user-123", "session-123");
    }

    @Test
    void connectAuthPending_withValidJwt_acquiresLeaseAndAuthenticatesSession() {
      String token = "connect-token";
      Jwt jwt =
          Jwt.withTokenValue(token)
              .header("alg", "none")
              .claim("tenant_id", "tenant-456")
              .claim("user_id", "user-123")
              .build();
      when(jwtDecoder.decode(token)).thenReturn(jwt);

      Map<String, Object> sessionAttrs = new HashMap<>();
      sessionAttrs.put(WebSocketHandshakeInterceptor.AUTH_PENDING_ATTR, true);

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
      accessor.setSessionId("session-123");
      accessor.setSessionAttributes(sessionAttrs);
      accessor.addNativeHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      assertThat(result).isSameAs(message);
      assertThat(sessionAttrs)
          .containsEntry(WebSocketHandshakeInterceptor.TENANT_ID_ATTR, "tenant-456")
          .containsEntry(WebSocketHandshakeInterceptor.USER_ID_ATTR, "user-123");
      assertThat(sessionAttrs).doesNotContainKey(WebSocketHandshakeInterceptor.AUTH_PENDING_ATTR);
      verify(connectionRegistry).tryAcquireConnection("tenant-456", "user-123", "session-123");
    }

    @Test
    void connectDuplicate_returnsErrorAndClosesSession() {
      ConnectionInfo existing = new ConnectionInfo("existing-session", "other-node", Instant.now());
      when(connectionRegistry.tryAcquireConnection("tenant-456", "user-123", "session-123"))
          .thenReturn(AcquireResult.alreadyExists(existing));

      Map<String, Object> sessionAttrs = new HashMap<>();
      sessionAttrs.put(WebSocketHandshakeInterceptor.TENANT_ID_ATTR, "tenant-456");
      sessionAttrs.put(WebSocketHandshakeInterceptor.USER_ID_ATTR, "user-123");

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
      accessor.setSessionId("session-123");
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      StompHeaderAccessor resultAccessor = StompHeaderAccessor.wrap(Objects.requireNonNull(result));
      assertThat(resultAccessor.getCommand()).isEqualTo(StompCommand.ERROR);
      assertThat(resultAccessor.getMessage()).contains("Connection limit exceeded");
      verify(sessionHandleRegistry).closeSession("session-123", CloseStatus.POLICY_VIOLATION);
    }

    @Test
    void subscribeRejectsUnknownTopicPattern() {
      Map<String, Object> sessionAttrs = authenticatedSession();
      when(connectionRegistry.isActiveSession("tenant-456", "user-123", "session-123"))
          .thenReturn(true);

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
      accessor.setSessionId("session-123");
      accessor.setDestination("/topic/broadcast");
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      StompHeaderAccessor resultAccessor = StompHeaderAccessor.wrap(Objects.requireNonNull(result));
      assertThat(resultAccessor.getCommand()).isEqualTo(StompCommand.ERROR);
      assertThat(resultAccessor.getMessage()).contains("Invalid destination");
    }

    @Test
    void subscribeRejectsWhenNotActiveSessionOwner() {
      Map<String, Object> sessionAttrs = authenticatedSession();
      when(connectionRegistry.isActiveSession("tenant-456", "user-123", "session-123"))
          .thenReturn(false);

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
      accessor.setSessionId("session-123");
      accessor.setDestination("/topic/tm/11111111-1111-1111-1111-111111111111");
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      StompHeaderAccessor resultAccessor = StompHeaderAccessor.wrap(Objects.requireNonNull(result));
      assertThat(resultAccessor.getCommand()).isEqualTo(StompCommand.ERROR);
      assertThat(resultAccessor.getMessage()).contains("Session is not active");
      verify(sessionHandleRegistry).closeSession("session-123", CloseStatus.POLICY_VIOLATION);
    }

    @Test
    void allowsAuthorizedSubscriptionWhenSessionIsActiveOwner() {
      String tmId = "11111111-1111-1111-1111-111111111111";
      when(connectionRegistry.isActiveSession("tenant-456", "user-123", "session-123"))
          .thenReturn(true);
      when(checkResourceAccess.canAccessResource(
              eq("tenant-456"), eq("user-123"), eq("TRANSLATION_MEMORY"), eq(tmId)))
          .thenReturn(AuthzResult.allow());

      Map<String, Object> sessionAttrs = authenticatedSession();
      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
      accessor.setSessionId("session-123");
      accessor.setDestination("/topic/tm/" + tmId);
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      assertThat(result).isSameAs(message);
      verify(connectionRegistry).refreshLease("tenant-456", "user-123", "session-123");
    }

    @Test
    void rejectsAuthPendingSubscribeBeforeConnect() {
      Map<String, Object> sessionAttrs = new HashMap<>();
      sessionAttrs.put(WebSocketHandshakeInterceptor.AUTH_PENDING_ATTR, true);

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
      accessor.setSessionId("session-123");
      accessor.setDestination("/topic/tm/11111111-1111-1111-1111-111111111111");
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      StompHeaderAccessor resultAccessor = StompHeaderAccessor.wrap(Objects.requireNonNull(result));
      assertThat(resultAccessor.getCommand()).isEqualTo(StompCommand.ERROR);
      assertThat(resultAccessor.getMessage()).contains("CONNECT with Authorization required");
    }
  }

  private Map<String, Object> authenticatedSession() {
    Map<String, Object> sessionAttrs = new HashMap<>();
    sessionAttrs.put(WebSocketHandshakeInterceptor.TENANT_ID_ATTR, "tenant-456");
    sessionAttrs.put(WebSocketHandshakeInterceptor.USER_ID_ATTR, "user-123");
    return sessionAttrs;
  }

  private void injectField(String name, @Nullable Object value) {
    try {
      var field = AuthorizationChannelInterceptor.class.getDeclaredField(name);
      field.setAccessible(true);
      field.set(interceptor, value);
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }
}
