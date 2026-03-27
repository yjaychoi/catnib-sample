package com.catnib.poc.realtime.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.platform.Authorities;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.ratelimit.DistributedRateLimiter;
import com.catnib.poc.platform.ratelimit.RateLimitDecision;
import com.catnib.poc.platform.ratelimit.RateLimitKey;
import com.catnib.poc.platform.ratelimit.RateLimitScope;
import com.catnib.poc.realtime.infrastructure.WebSocketConnectionRegistry;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.AcquireResult;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.ConnectionInfo;
import com.catnib.poc.realtime.infrastructure.session.WebSocketSessionHandleRegistry;
import com.catnib.poc.realtime.infrastructure.websocket.AuthorizationChannelInterceptor;
import com.catnib.poc.realtime.usecase.AuthzResult;
import com.catnib.poc.realtime.usecase.CheckResourceAccess;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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

  private static final String TENANT_ID = "00000000-0000-0000-0000-000000000011";
  private static final String USER_ID = "00000000-0000-0000-0000-000000000022";
  private static final String SESSION_ID = "session-123";

  private AuthorizationChannelInterceptor interceptor;
  private CheckResourceAccess checkResourceAccess;
  private WebSocketConnectionRegistry connectionRegistry;
  private WebSocketSessionHandleRegistry sessionHandleRegistry;
  private DistributedRateLimiter rateLimiter;
  private MessageChannel channel;
  private JwtDecoder jwtDecoder;
  private RealtimeRouteRegistry routeRegistry;

  @BeforeEach
  void setUp() {
    checkResourceAccess = mock(CheckResourceAccess.class);
    connectionRegistry = mock(WebSocketConnectionRegistry.class);
    sessionHandleRegistry = mock(WebSocketSessionHandleRegistry.class);
    rateLimiter = mock(DistributedRateLimiter.class);
    channel = mock(MessageChannel.class);
    jwtDecoder = mock(JwtDecoder.class);
    routeRegistry = new RealtimeRouteRegistry();

    interceptor =
        new AuthorizationChannelInterceptor(
            checkResourceAccess,
            connectionRegistry,
            sessionHandleRegistry,
            rateLimiter,
            routeRegistry,
            jwtDecoder);

    when(rateLimiter.tryConsume(any(), eq(1))).thenReturn(RateLimitDecision.allow(100));
    when(connectionRegistry.isActiveSessionEnforced()).thenReturn(true);
    when(connectionRegistry.refreshLease(TENANT_ID, USER_ID, SESSION_ID)).thenReturn(true);
    when(connectionRegistry.tryAcquireConnection(TENANT_ID, USER_ID, SESSION_ID))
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
    void sendUnknownDestination_failsClosedAndIsRateLimitedBeforeValidation() {
      Map<String, Object> sessionAttrs = authenticatedSession();
      when(connectionRegistry.isActiveSession(TENANT_ID, USER_ID, SESSION_ID)).thenReturn(true);

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
      accessor.setSessionId(SESSION_ID);
      accessor.setSessionAttributes(sessionAttrs);
      accessor.setDestination("/app/ping");
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      StompHeaderAccessor resultAccessor = StompHeaderAccessor.wrap(Objects.requireNonNull(result));
      assertThat(resultAccessor.getCommand()).isEqualTo(StompCommand.ERROR);
      assertThat(resultAccessor.getMessage()).contains("Invalid destination");

      ArgumentCaptor<RateLimitKey> keyCaptor = ArgumentCaptor.forClass(RateLimitKey.class);
      verify(rateLimiter).tryConsume(keyCaptor.capture(), eq(1));
      assertThat(keyCaptor.getValue().scope()).isEqualTo(RateLimitScope.WS_SEND);
      assertThat(keyCaptor.getValue().routeKey()).isEqualTo("send-route:UNKNOWN");
    }

    @Test
    void sendMissingSessionIdentity_failsClosed() {
      Map<String, Object> sessionAttrs = new HashMap<>();

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
      accessor.setSessionId(SESSION_ID);
      accessor.setSessionAttributes(sessionAttrs);
      accessor.setDestination("/app/ping");
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      StompHeaderAccessor resultAccessor = StompHeaderAccessor.wrap(Objects.requireNonNull(result));
      assertThat(resultAccessor.getCommand()).isEqualTo(StompCommand.ERROR);
      assertThat(resultAccessor.getMessage()).contains("Unauthenticated WebSocket session");
    }

    @Test
    void sendMatchedRoute_callsAuthorizationWithWriteAction() {
      String projectId = "33333333-3333-3333-3333-333333333333";
      routeRegistry =
          new RealtimeRouteRegistry(
              List.of(
                  RealtimeRouteRegistry.route(
                      StompCommand.SEND,
                      "send-route:PROJECT_COMMAND",
                      null,
                      ResourceType.PROJECT,
                      "projectId",
                      ResourceAction.WRITE,
                      RealtimeRouteRegistry.literal("app"),
                      RealtimeRouteRegistry.literal("projects"),
                      RealtimeRouteRegistry.uuidVariable("projectId"),
                      RealtimeRouteRegistry.literal("rename"))));
      interceptor =
          new AuthorizationChannelInterceptor(
              checkResourceAccess,
              connectionRegistry,
              sessionHandleRegistry,
              rateLimiter,
              routeRegistry,
              jwtDecoder);
      when(connectionRegistry.isActiveSession(TENANT_ID, USER_ID, SESSION_ID)).thenReturn(true);
      when(connectionRegistry.refreshLease(TENANT_ID, USER_ID, SESSION_ID)).thenReturn(true);
      when(checkResourceAccess.canAccessResource(
              eq(TENANT_ID),
              eq(USER_ID),
              eq(ResourceType.PROJECT),
              eq(projectId),
              eq(ResourceAction.WRITE),
              anyList()))
          .thenReturn(AuthzResult.allow());

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
      accessor.setSessionId(SESSION_ID);
      accessor.setSessionAttributes(authenticatedSession());
      accessor.setDestination("/app/projects/" + projectId + "/rename");
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      assertThat(result).isSameAs(message);
      verify(checkResourceAccess)
          .canAccessResource(
              eq(TENANT_ID),
              eq(USER_ID),
              eq(ResourceType.PROJECT),
              eq(projectId),
              eq(ResourceAction.WRITE),
              anyList());
      ArgumentCaptor<RateLimitKey> keyCaptor = ArgumentCaptor.forClass(RateLimitKey.class);
      verify(rateLimiter).tryConsume(keyCaptor.capture(), eq(1));
      assertThat(keyCaptor.getValue().scope()).isEqualTo(RateLimitScope.WS_SEND);
      assertThat(keyCaptor.getValue().routeKey()).isEqualTo("send-route:PROJECT_COMMAND");
    }

    @Test
    void connectAuthPending_withValidJwt_acquiresLeaseAndAuthenticatesSession() {
      String token = "connect-token";
      Jwt jwt =
          Jwt.withTokenValue(token)
              .header("alg", "none")
              .claim("tenant_id", TENANT_ID)
              .claim("user_id", USER_ID)
              .claim("scope", "read write")
              .build();
      when(jwtDecoder.decode(token)).thenReturn(jwt);

      Map<String, Object> sessionAttrs = new HashMap<>();
      sessionAttrs.put(WebSocketHandshakeInterceptor.AUTH_PENDING_ATTR, true);

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
      accessor.setSessionId(SESSION_ID);
      accessor.setSessionAttributes(sessionAttrs);
      accessor.addNativeHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      assertThat(result).isSameAs(message);
      assertThat(sessionAttrs)
          .containsEntry(WebSocketHandshakeInterceptor.TENANT_ID_ATTR, TENANT_ID)
          .containsEntry(WebSocketHandshakeInterceptor.USER_ID_ATTR, USER_ID)
          .containsEntry(
              WebSocketHandshakeInterceptor.AUTHORITIES_ATTR,
              List.of(Authorities.SCOPE_READ, Authorities.SCOPE_WRITE));
      assertThat(sessionAttrs).doesNotContainKey(WebSocketHandshakeInterceptor.AUTH_PENDING_ATTR);
      verify(connectionRegistry).tryAcquireConnection(TENANT_ID, USER_ID, SESSION_ID);
    }

    @Test
    void connectDuplicate_returnsErrorAndClosesSession() {
      ConnectionInfo existing = new ConnectionInfo("existing-session", "other-node", Instant.now());
      when(connectionRegistry.tryAcquireConnection(TENANT_ID, USER_ID, SESSION_ID))
          .thenReturn(AcquireResult.alreadyExists(existing));

      Map<String, Object> sessionAttrs = new HashMap<>();
      sessionAttrs.put(WebSocketHandshakeInterceptor.TENANT_ID_ATTR, TENANT_ID);
      sessionAttrs.put(WebSocketHandshakeInterceptor.USER_ID_ATTR, USER_ID);
      sessionAttrs.put(
          WebSocketHandshakeInterceptor.AUTHORITIES_ATTR,
          List.of(Authorities.SCOPE_READ, Authorities.SCOPE_WRITE));

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
      accessor.setSessionId(SESSION_ID);
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      StompHeaderAccessor resultAccessor = StompHeaderAccessor.wrap(Objects.requireNonNull(result));
      assertThat(resultAccessor.getCommand()).isEqualTo(StompCommand.ERROR);
      assertThat(resultAccessor.getMessage())
          .isEqualTo("Connection limit exceeded. An active session already exists.");
      assertThat(resultAccessor.getMessage()).doesNotContain("existing-session");
      verify(sessionHandleRegistry).closeSession(SESSION_ID, CloseStatus.POLICY_VIOLATION);
    }

    @Test
    void connectDuplicateWithoutExistingMetadata_returnsGenericLimitError() {
      when(connectionRegistry.tryAcquireConnection(TENANT_ID, USER_ID, SESSION_ID))
          .thenReturn(AcquireResult.alreadyExistsUnknown());

      Map<String, Object> sessionAttrs = authenticatedSession();
      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
      accessor.setSessionId(SESSION_ID);
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      StompHeaderAccessor resultAccessor = StompHeaderAccessor.wrap(Objects.requireNonNull(result));
      assertThat(resultAccessor.getCommand()).isEqualTo(StompCommand.ERROR);
      assertThat(resultAccessor.getMessage())
          .contains("Connection limit exceeded. An active session already exists.");
      assertThat(resultAccessor.getMessage()).doesNotContain("Active session id is");
      verify(sessionHandleRegistry).closeSession(SESSION_ID, CloseStatus.POLICY_VIOLATION);
    }

    @Test
    void subscribeRejectsUnknownTopicPattern() {
      Map<String, Object> sessionAttrs = authenticatedSession();
      when(connectionRegistry.isActiveSession(TENANT_ID, USER_ID, SESSION_ID)).thenReturn(true);

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
      accessor.setSessionId(SESSION_ID);
      accessor.setDestination("/topic/broadcast");
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      StompHeaderAccessor resultAccessor = StompHeaderAccessor.wrap(Objects.requireNonNull(result));
      assertThat(resultAccessor.getCommand()).isEqualTo(StompCommand.ERROR);
      assertThat(resultAccessor.getMessage()).contains("Invalid destination");

      ArgumentCaptor<RateLimitKey> keyCaptor = ArgumentCaptor.forClass(RateLimitKey.class);
      verify(rateLimiter).tryConsume(keyCaptor.capture(), eq(1));
      assertThat(keyCaptor.getValue().routeKey()).isEqualTo("topic-type:UNKNOWN");
    }

    @Test
    void subscribeRejectsWhenNotActiveSessionOwner() {
      Map<String, Object> sessionAttrs = authenticatedSession();
      when(connectionRegistry.isActiveSession(TENANT_ID, USER_ID, SESSION_ID)).thenReturn(false);

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
      accessor.setSessionId(SESSION_ID);
      accessor.setDestination("/topic/tm/11111111-1111-1111-1111-111111111111");
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      StompHeaderAccessor resultAccessor = StompHeaderAccessor.wrap(Objects.requireNonNull(result));
      assertThat(resultAccessor.getCommand()).isEqualTo(StompCommand.ERROR);
      assertThat(resultAccessor.getMessage()).contains("Session is not active");
      verify(sessionHandleRegistry).closeSession(SESSION_ID, CloseStatus.POLICY_VIOLATION);
    }

    @Test
    void allowsAuthorizedSubscriptionWhenSessionIsActiveOwner() {
      String tmId = "11111111-1111-1111-1111-111111111111";
      when(connectionRegistry.isActiveSession(TENANT_ID, USER_ID, SESSION_ID)).thenReturn(true);
      when(checkResourceAccess.canAccessResource(
              eq(TENANT_ID),
              eq(USER_ID),
              eq(ResourceType.TRANSLATION_MEMORY),
              eq(tmId),
              eq(ResourceAction.SUBSCRIBE),
              anyList()))
          .thenReturn(AuthzResult.allow());

      Map<String, Object> sessionAttrs = authenticatedSession();
      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
      accessor.setSessionId(SESSION_ID);
      accessor.setDestination("/topic/tm/" + tmId);
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      assertThat(result).isSameAs(message);
      verify(connectionRegistry).refreshLease(TENANT_ID, USER_ID, SESSION_ID);
    }

    @Test
    void subscribeLimiterRouteKey_isStableAcrossResourceIdsForSameTopicType() {
      when(connectionRegistry.isActiveSession(TENANT_ID, USER_ID, SESSION_ID)).thenReturn(true);
      when(checkResourceAccess.canAccessResource(
              eq(TENANT_ID),
              eq(USER_ID),
              any(),
              anyString(),
              eq(ResourceAction.SUBSCRIBE),
              anyList()))
          .thenReturn(AuthzResult.allow());

      Message<?> first =
          subscribeMessage(
              "/topic/tm/11111111-1111-1111-1111-111111111111", authenticatedSession());
      Message<?> second =
          subscribeMessage(
              "/topic/tm/22222222-2222-2222-2222-222222222222", authenticatedSession());

      interceptor.preSend(first, channel);
      interceptor.preSend(second, channel);

      ArgumentCaptor<RateLimitKey> keyCaptor = ArgumentCaptor.forClass(RateLimitKey.class);
      verify(rateLimiter, times(2)).tryConsume(keyCaptor.capture(), eq(1));
      assertThat(keyCaptor.getAllValues())
          .extracting(RateLimitKey::routeKey)
          .containsExactly("topic-type:TRANSLATION_MEMORY", "topic-type:TRANSLATION_MEMORY");
    }

    @Test
    void subscribeLimiterRouteKey_distinguishesTopicTypes() {
      when(connectionRegistry.isActiveSession(TENANT_ID, USER_ID, SESSION_ID)).thenReturn(true);
      when(checkResourceAccess.canAccessResource(
              eq(TENANT_ID),
              eq(USER_ID),
              any(),
              anyString(),
              eq(ResourceAction.SUBSCRIBE),
              anyList()))
          .thenReturn(AuthzResult.allow());

      Message<?> tmMessage =
          subscribeMessage(
              "/topic/tm/11111111-1111-1111-1111-111111111111", authenticatedSession());
      Message<?> projectMessage =
          subscribeMessage(
              "/topic/project/22222222-2222-2222-2222-222222222222", authenticatedSession());

      interceptor.preSend(tmMessage, channel);
      interceptor.preSend(projectMessage, channel);

      ArgumentCaptor<RateLimitKey> keyCaptor = ArgumentCaptor.forClass(RateLimitKey.class);
      verify(rateLimiter, times(2)).tryConsume(keyCaptor.capture(), eq(1));
      assertThat(keyCaptor.getAllValues())
          .extracting(RateLimitKey::routeKey)
          .containsExactly("topic-type:TRANSLATION_MEMORY", "topic-type:PROJECT");
    }

    @Test
    void routesProjectTopicToProjectResourceTypeAuthorization() {
      String projectId = "22222222-2222-2222-2222-222222222222";
      when(connectionRegistry.isActiveSession(TENANT_ID, USER_ID, SESSION_ID)).thenReturn(true);
      when(checkResourceAccess.canAccessResource(
              eq(TENANT_ID),
              eq(USER_ID),
              eq(ResourceType.PROJECT),
              eq(projectId),
              eq(ResourceAction.SUBSCRIBE),
              anyList()))
          .thenReturn(AuthzResult.allow());

      Map<String, Object> sessionAttrs = authenticatedSession();
      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
      accessor.setSessionId(SESSION_ID);
      accessor.setDestination("/topic/project/" + projectId);
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      assertThat(result).isSameAs(message);
    }

    @Test
    void rejectsAuthPendingSubscribeBeforeConnect() {
      Map<String, Object> sessionAttrs = new HashMap<>();
      sessionAttrs.put(WebSocketHandshakeInterceptor.AUTH_PENDING_ATTR, true);

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
      accessor.setSessionId(SESSION_ID);
      accessor.setDestination("/topic/tm/11111111-1111-1111-1111-111111111111");
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      StompHeaderAccessor resultAccessor = StompHeaderAccessor.wrap(Objects.requireNonNull(result));
      assertThat(resultAccessor.getCommand()).isEqualTo(StompCommand.ERROR);
      assertThat(resultAccessor.getMessage()).contains("CONNECT with Authorization required");
    }

    @Test
    void connectAuthPendingMissingAuthorization_consumesAuthFailureBucket() {
      Map<String, Object> sessionAttrs = new HashMap<>();
      sessionAttrs.put(WebSocketHandshakeInterceptor.AUTH_PENDING_ATTR, true);
      sessionAttrs.put(WebSocketHandshakeInterceptor.CLIENT_IP_ATTR, "203.0.113.9");

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
      accessor.setSessionId(SESSION_ID);
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      StompHeaderAccessor resultAccessor = StompHeaderAccessor.wrap(Objects.requireNonNull(result));
      assertThat(resultAccessor.getCommand()).isEqualTo(StompCommand.ERROR);
      assertThat(resultAccessor.getMessage()).contains("Missing Authorization header");

      ArgumentCaptor<RateLimitKey> keyCaptor = ArgumentCaptor.forClass(RateLimitKey.class);
      verify(rateLimiter).tryConsume(keyCaptor.capture(), eq(1));
      assertThat(keyCaptor.getValue().scope()).isEqualTo(RateLimitScope.WS_CONNECT_AUTH_FAILURE);
      assertThat(keyCaptor.getValue().fallbackIdentity()).isEqualTo("203.0.113.9");
    }

    @Test
    void subscribeMissingDestination_isRateLimitedBeforeValidation() {
      when(connectionRegistry.isActiveSession(TENANT_ID, USER_ID, SESSION_ID)).thenReturn(true);
      when(rateLimiter.tryConsume(any(RateLimitKey.class), eq(1)))
          .thenReturn(RateLimitDecision.deny(0, java.time.Duration.ofSeconds(2)));

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
      accessor.setSessionId(SESSION_ID);
      accessor.setSessionAttributes(authenticatedSession());
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      StompHeaderAccessor resultAccessor = StompHeaderAccessor.wrap(Objects.requireNonNull(result));
      assertThat(resultAccessor.getCommand()).isEqualTo(StompCommand.ERROR);
      assertThat(resultAccessor.getMessage()).contains("Rate limit exceeded");

      ArgumentCaptor<RateLimitKey> keyCaptor = ArgumentCaptor.forClass(RateLimitKey.class);
      verify(rateLimiter).tryConsume(keyCaptor.capture(), eq(1));
      assertThat(keyCaptor.getValue().routeKey()).isEqualTo("topic-type:UNKNOWN");
    }
  }

  private Map<String, Object> authenticatedSession() {
    Map<String, Object> sessionAttrs = new HashMap<>();
    sessionAttrs.put(WebSocketHandshakeInterceptor.TENANT_ID_ATTR, TENANT_ID);
    sessionAttrs.put(WebSocketHandshakeInterceptor.USER_ID_ATTR, USER_ID);
    sessionAttrs.put(
        WebSocketHandshakeInterceptor.AUTHORITIES_ATTR,
        List.of(Authorities.SCOPE_READ, Authorities.SCOPE_WRITE));
    return sessionAttrs;
  }

  private Message<?> subscribeMessage(String destination, Map<String, Object> sessionAttributes) {
    StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
    accessor.setSessionId(SESSION_ID);
    accessor.setDestination(destination);
    accessor.setSessionAttributes(sessionAttributes);
    return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
  }
}
