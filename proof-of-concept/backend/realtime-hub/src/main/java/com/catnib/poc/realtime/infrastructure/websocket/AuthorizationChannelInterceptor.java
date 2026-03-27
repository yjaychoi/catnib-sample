package com.catnib.poc.realtime.infrastructure.websocket;

import com.catnib.poc.platform.authz.ApiScopePolicy;
import com.catnib.poc.platform.ratelimit.DistributedRateLimiter;
import com.catnib.poc.platform.ratelimit.RateLimitDecision;
import com.catnib.poc.platform.ratelimit.RateLimitKey;
import com.catnib.poc.platform.ratelimit.RateLimitScope;
import com.catnib.poc.platform.security.AuthorityMappings;
import com.catnib.poc.platform.security.JwtClaims;
import com.catnib.poc.realtime.infrastructure.WebSocketConnectionRegistry;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.AcquireResult;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.ConnectionInfo;
import com.catnib.poc.realtime.infrastructure.session.WebSocketSessionHandleRegistry;
import com.catnib.poc.realtime.security.RealtimeRouteRegistry;
import com.catnib.poc.realtime.security.WebSocketHandshakeInterceptor;
import com.catnib.poc.realtime.usecase.AuthzResult;
import com.catnib.poc.realtime.usecase.CheckResourceAccess;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.socket.CloseStatus;

/**
 * Intercepts STOMP CONNECT and SUBSCRIBE commands to authorize resource access.
 *
 * <p>CONNECT is used to complete authentication when the handshake was auth-pending (browser-safe
 * auth). Protected routes are registry-owned and fail closed unless explicitly registered.
 */
@Component
public class AuthorizationChannelInterceptor implements ChannelInterceptor {

  private static final Logger log = LoggerFactory.getLogger(AuthorizationChannelInterceptor.class);
  private static final String BEARER_PREFIX = "Bearer ";

  private final CheckResourceAccess checkResourceAccess;
  private final WebSocketConnectionRegistry connectionRegistry;
  private final WebSocketSessionHandleRegistry sessionHandleRegistry;
  private final DistributedRateLimiter distributedRateLimiter;
  private final RealtimeRouteRegistry routeRegistry;
  private final @Nullable JwtDecoder jwtDecoder;

  @Autowired
  public AuthorizationChannelInterceptor(
      CheckResourceAccess checkResourceAccess,
      WebSocketConnectionRegistry connectionRegistry,
      WebSocketSessionHandleRegistry sessionHandleRegistry,
      DistributedRateLimiter distributedRateLimiter,
      RealtimeRouteRegistry routeRegistry,
      ObjectProvider<JwtDecoder> jwtDecoderProvider) {
    this(
        checkResourceAccess,
        connectionRegistry,
        sessionHandleRegistry,
        distributedRateLimiter,
        routeRegistry,
        jwtDecoderProvider.getIfAvailable());
  }

  public AuthorizationChannelInterceptor(
      CheckResourceAccess checkResourceAccess,
      WebSocketConnectionRegistry connectionRegistry,
      WebSocketSessionHandleRegistry sessionHandleRegistry,
      DistributedRateLimiter distributedRateLimiter,
      RealtimeRouteRegistry routeRegistry,
      @Nullable JwtDecoder jwtDecoder) {
    this.checkResourceAccess = checkResourceAccess;
    this.connectionRegistry = connectionRegistry;
    this.sessionHandleRegistry = sessionHandleRegistry;
    this.distributedRateLimiter = distributedRateLimiter;
    this.routeRegistry = routeRegistry;
    this.jwtDecoder = jwtDecoder;
  }

  @Override
  public @Nullable Message<?> preSend(Message<?> message, MessageChannel channel) {
    StompHeaderAccessor accessor =
        MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);

    if (accessor == null) {
      return message;
    }

    if (accessor.getCommand() == StompCommand.CONNECT) {
      return handleConnect(accessor, message);
    }

    if (accessor.getCommand() != StompCommand.SUBSCRIBE
        && accessor.getCommand() != StompCommand.SEND) {
      return message;
    }

    return handleProtectedRoute(accessor, message);
  }

  private @Nullable Message<?> handleProtectedRoute(
      StompHeaderAccessor accessor, Message<?> message) {
    StompCommand command = Objects.requireNonNull(accessor.getCommand());
    @Nullable String destination = accessor.getDestination();
    Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
    if (sessionAttributes == null) {
      log.warn("No session attributes for {} to {}", command, destination);
      return createErrorMessage(accessor.getSessionId(), "Missing session attributes", destination);
    }

    boolean authPending =
        Boolean.TRUE.equals(sessionAttributes.get(WebSocketHandshakeInterceptor.AUTH_PENDING_ATTR));
    if (authPending) {
      log.warn("{} attempted before authentication (authPending) for {}", command, destination);
      return createErrorMessage(
          accessor.getSessionId(), "CONNECT with Authorization required", destination);
    }

    String userId = (String) sessionAttributes.get(WebSocketHandshakeInterceptor.USER_ID_ATTR);
    String tenantId = (String) sessionAttributes.get(WebSocketHandshakeInterceptor.TENANT_ID_ATTR);
    List<String> authorities = sessionAuthorities(sessionAttributes);

    if (userId == null || tenantId == null) {
      log.warn("Missing user/tenant in session for {} to {}", command, destination);
      return createErrorMessage(
          accessor.getSessionId(), "Unauthenticated WebSocket session", destination);
    }
    if (authorities.isEmpty()) {
      return createErrorMessage(
          accessor.getSessionId(), "Missing authorities in session", destination);
    }
    if (command == StompCommand.SUBSCRIBE && !ApiScopePolicy.hasReadScope(authorities)) {
      return createErrorMessage(
          accessor.getSessionId(), "Missing required read scope for subscription", destination);
    }
    if (command == StompCommand.SEND && !ApiScopePolicy.hasWriteScope(authorities)) {
      return createErrorMessage(
          accessor.getSessionId(), "Missing required write scope for send operation", destination);
    }
    @Nullable String sessionId = accessor.getSessionId();
    if (sessionId == null) {
      log.warn("Missing sessionId for {} to {}", command, destination);
      return createErrorMessage(null, "Missing session id", destination);
    }

    if (connectionRegistry.isActiveSessionEnforced()
        && !isActiveSessionOwner(tenantId, userId, sessionId)) {
      closeSession(sessionId);
      return createErrorMessage(sessionId, "Session is not active for this user", destination);
    }

    String routeKey = routeRegistry.routeKeyOrUnknown(command, destination);
    RateLimitScope rateLimitScope =
        command == StompCommand.SEND ? RateLimitScope.WS_SEND : RateLimitScope.WS_SUBSCRIBE;
    RateLimitDecision decision =
        distributedRateLimiter.tryConsume(
            RateLimitKey.forUser(rateLimitScope, tenantId, userId, routeKey), 1);
    if (!decision.allowed()) {
      return createErrorMessage(sessionId, toRateLimitErrorMessage(decision), destination);
    }

    Optional<RealtimeRouteRegistry.RealtimeRouteMatch> routeMatch =
        routeRegistry.match(command, destination);
    if (routeMatch.isEmpty()) {
      log.warn("Rejected {} to invalid destination: {}", command, destination);
      return createErrorMessage(accessor.getSessionId(), "Invalid destination", destination);
    }

    RealtimeRouteRegistry.RealtimeRouteMatch protectedRoute = routeMatch.get();

    AuthzResult result =
        checkResourceAccess.canAccessResource(
            tenantId,
            userId,
            protectedRoute.resourceType(),
            protectedRoute.resourceId(),
            protectedRoute.resourceAction(),
            authorities);

    if (!result.allowed()) {
      if (result.isError()) {
        log.error(
            "Authorization service error for {} to {} by user {} tenant {}: {}",
            command,
            destination,
            userId,
            tenantId,
            result.reason());
        return createErrorMessage(
            sessionId, "Service temporarily unavailable. Please try again later.", destination);
      } else {
        log.warn(
            "Unauthorized {} to {} by user {} tenant {}: {}",
            command,
            destination,
            userId,
            tenantId,
            result.reason());
        return createErrorMessage(sessionId, "Access denied: " + result.reason(), destination);
      }
    }

    if (!connectionRegistry.refreshLease(tenantId, userId, sessionId)) {
      closeSession(sessionId);
      return createErrorMessage(sessionId, "Session lease is no longer active", destination);
    }

    log.debug("Authorized {} to {} by user {}", command, destination, userId);
    return message;
  }

  private @Nullable Message<?> handleConnect(StompHeaderAccessor accessor, Message<?> message) {
    Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
    if (sessionAttributes == null) {
      log.warn("CONNECT without session attributes");
      return createErrorMessage(accessor.getSessionId(), "Missing session attributes", null);
    }

    boolean authPending =
        Boolean.TRUE.equals(sessionAttributes.get(WebSocketHandshakeInterceptor.AUTH_PENDING_ATTR));
    if (!authPending) {
      return registerConnectionLease(accessor, sessionAttributes, message);
    }

    String clientIp = clientIpForConnectAuthFailure(sessionAttributes);
    String authHeader = accessor.getFirstNativeHeader(HttpHeaders.AUTHORIZATION);
    if (!StringUtils.hasText(authHeader)) {
      log.warn("CONNECT missing Authorization header");
      return rejectConnectAuthFailure(
          accessor.getSessionId(), clientIp, "Missing Authorization header");
    }
    if (!authHeader.startsWith(BEARER_PREFIX)) {
      log.warn("CONNECT Authorization header not Bearer");
      return rejectConnectAuthFailure(
          accessor.getSessionId(), clientIp, "Invalid Authorization header");
    }
    if (jwtDecoder == null) {
      log.warn("CONNECT received Authorization header but JwtDecoder is not configured");
      return rejectConnectAuthFailure(
          accessor.getSessionId(), clientIp, "Authentication service unavailable");
    }

    String token = authHeader.substring(BEARER_PREFIX.length());
    try {
      Jwt jwt = jwtDecoder.decode(token);
      String tenantId = jwt.getClaimAsString(JwtClaims.TENANT_ID);
      String userId = jwt.getClaimAsString(JwtClaims.USER_ID);
      List<String> authorities = AuthorityMappings.fromJwtClaims(jwt);
      if (!StringUtils.hasText(tenantId) || !StringUtils.hasText(userId) || authorities.isEmpty()) {
        log.warn("CONNECT JWT missing required claims");
        return rejectConnectAuthFailure(
            accessor.getSessionId(), clientIp, "JWT missing required claims");
      }

      sessionAttributes.put(WebSocketHandshakeInterceptor.TENANT_ID_ATTR, tenantId);
      sessionAttributes.put(WebSocketHandshakeInterceptor.USER_ID_ATTR, userId);
      sessionAttributes.put(WebSocketHandshakeInterceptor.AUTHORITIES_ATTR, authorities);
      sessionAttributes.remove(WebSocketHandshakeInterceptor.AUTH_PENDING_ATTR);
      log.debug("WebSocket authenticated via STOMP CONNECT: tenant={}, user={}", tenantId, userId);
      return registerConnectionLease(accessor, sessionAttributes, message);
    } catch (Exception e) {
      log.warn("CONNECT JWT validation failed: {}", e.getMessage());
      return rejectConnectAuthFailure(accessor.getSessionId(), clientIp, "Invalid JWT");
    }
  }

  private @Nullable Message<?> registerConnectionLease(
      StompHeaderAccessor accessor, Map<String, Object> sessionAttributes, Message<?> message) {
    String tenantId = (String) sessionAttributes.get(WebSocketHandshakeInterceptor.TENANT_ID_ATTR);
    String userId = (String) sessionAttributes.get(WebSocketHandshakeInterceptor.USER_ID_ATTR);
    String sessionId = accessor.getSessionId();

    if (!StringUtils.hasText(tenantId)
        || !StringUtils.hasText(userId)
        || !StringUtils.hasText(sessionId)) {
      return createErrorMessage(sessionId, "Missing user/tenant in session", null);
    }

    RateLimitDecision connectDecision =
        distributedRateLimiter.tryConsume(
            RateLimitKey.forUser(RateLimitScope.WS_CONNECT, tenantId, userId, "connect"), 1);
    if (!connectDecision.allowed()) {
      return createErrorMessage(sessionId, toRateLimitErrorMessage(connectDecision), null);
    }

    AcquireResult acquireResult =
        connectionRegistry.tryAcquireConnection(tenantId, userId, sessionId);
    if (acquireResult.status()
        == com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.AcquireStatus
            .ALREADY_EXISTS) {
      closeSession(sessionId);
      ConnectionInfo existing = acquireResult.existingConnection();
      if (existing == null) {
        log.warn(
            "Duplicate CONNECT rejected for tenant={} user={} session={}",
            tenantId,
            userId,
            sessionId);
      } else {
        log.warn(
            "Duplicate CONNECT rejected for tenant={} user={} session={} existingSession={} existingInstance={}",
            tenantId,
            userId,
            sessionId,
            existing.sessionId(),
            existing.instanceId());
      }
      return createErrorMessage(
          sessionId, "Connection limit exceeded. An active session already exists.", null);
    }

    return message;
  }

  private boolean isActiveSessionOwner(String tenantId, String userId, String sessionId) {
    try {
      return connectionRegistry.isActiveSession(tenantId, userId, sessionId);
    } catch (RuntimeException e) {
      log.error(
          "Active-session lease check failed for tenant={} user={} session={}: {}",
          tenantId,
          userId,
          sessionId,
          e.getMessage());
      return false;
    }
  }

  private void closeSession(@Nullable String sessionId) {
    if (sessionId == null) {
      return;
    }
    sessionHandleRegistry.closeSession(sessionId, CloseStatus.POLICY_VIOLATION);
  }

  private String toRateLimitErrorMessage(RateLimitDecision decision) {
    Duration retryAfter = decision.retryAfter();
    if (retryAfter == null) {
      return "Rate limit exceeded";
    }
    return "Rate limit exceeded. Retry after " + Math.max(1L, retryAfter.toSeconds()) + "s";
  }

  /**
   * Creates a STOMP ERROR message to send to the client.
   *
   * @param sessionId the WebSocket session ID
   * @param errorMessage the error message to send
   * @param destination the destination that was rejected
   * @return ERROR message
   */
  private Message<?> createErrorMessage(
      @Nullable String sessionId, String errorMessage, @Nullable String destination) {
    StompHeaderAccessor errorHeaders = StompHeaderAccessor.create(StompCommand.ERROR);
    errorHeaders.setMessage(errorMessage);
    if (destination != null) {
      errorHeaders.setDestination(destination);
    }
    if (sessionId != null) {
      errorHeaders.setSessionId(sessionId);
    }
    return MessageBuilder.createMessage(new byte[0], errorHeaders.getMessageHeaders());
  }

  private List<String> sessionAuthorities(Map<String, Object> sessionAttributes) {
    Object rawAuthorities = sessionAttributes.get(WebSocketHandshakeInterceptor.AUTHORITIES_ATTR);
    if (rawAuthorities instanceof List<?> list) {
      return AuthorityMappings.sanitizeAuthorityNames(
          list.stream().filter(String.class::isInstance).map(String.class::cast).toList());
    }
    return List.of();
  }

  private @Nullable Message<?> rejectConnectAuthFailure(
      @Nullable String sessionId, String clientIp, String errorMessage) {
    RateLimitDecision decision =
        distributedRateLimiter.tryConsume(
            RateLimitKey.forFallback(
                RateLimitScope.WS_CONNECT_AUTH_FAILURE, clientIp, "connect-auth"),
            1);
    if (!decision.allowed()) {
      return createErrorMessage(sessionId, toRateLimitErrorMessage(decision), null);
    }
    return createErrorMessage(sessionId, errorMessage, null);
  }

  private String clientIpForConnectAuthFailure(Map<String, Object> sessionAttributes) {
    Object rawClientIp = sessionAttributes.get(WebSocketHandshakeInterceptor.CLIENT_IP_ATTR);
    return rawClientIp instanceof String clientIp && !clientIp.isBlank() ? clientIp : "unknown";
  }
}
