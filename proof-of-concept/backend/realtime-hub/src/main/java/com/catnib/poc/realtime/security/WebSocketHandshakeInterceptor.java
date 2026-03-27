package com.catnib.poc.realtime.security;

import com.catnib.poc.platform.Authorities;
import com.catnib.poc.platform.TenantIds;
import com.catnib.poc.platform.UserIds;
import com.catnib.poc.platform.ratelimit.DistributedRateLimiter;
import com.catnib.poc.platform.ratelimit.RateLimitDecision;
import com.catnib.poc.platform.ratelimit.RateLimitKey;
import com.catnib.poc.platform.ratelimit.RateLimitScope;
import com.catnib.poc.platform.security.AuthorityMappings;
import com.catnib.poc.platform.security.DesktopRequestAuthState;
import com.catnib.poc.platform.security.JwtClaims;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * Validates authentication at WebSocket handshake time.
 *
 * <p>Extracts user and tenant IDs from the authentication context and stores them in WebSocket
 * session attributes for later use by the channel interceptor.
 *
 * <p><strong>SaaS Mode:</strong> Validates JWT from the Authorization header or from a configured
 * auth cookie and extracts tenant_id and user_id claims. If no token is available at handshake
 * time, the connection is allowed but marked as auth-pending and must authenticate on STOMP
 * CONNECT.
 *
 * <p><strong>Desktop Mode:</strong> Validates the X-Catnib-Desktop-Auth header against the
 * negotiated desktop request-auth state.
 */
@Component
public class WebSocketHandshakeInterceptor implements HandshakeInterceptor {

  private static final Logger log = LoggerFactory.getLogger(WebSocketHandshakeInterceptor.class);

  public static final String USER_ID_ATTR = "userId";
  public static final String TENANT_ID_ATTR = "tenantId";
  public static final String AUTHORITIES_ATTR = "authorities";
  public static final String AUTH_PENDING_ATTR = "authPending";
  public static final String CLIENT_IP_ATTR = "clientIp";

  private static final String DESKTOP_AUTH_HEADER = "X-Catnib-Desktop-Auth";
  private static final String BEARER_PREFIX = "Bearer ";
  private static final String DEFAULT_AUTH_COOKIE_NAME = "catnib_auth";

  private final @Nullable DesktopRequestAuthState desktopRequestAuthState;
  private final @Nullable JwtDecoder jwtDecoder;
  private final DistributedRateLimiter distributedRateLimiter;
  private final boolean trustForwardedFor;
  private final String authCookieName;

  @Autowired
  public WebSocketHandshakeInterceptor(
      ObjectProvider<DesktopRequestAuthState> desktopRequestAuthStateProvider,
      ObjectProvider<JwtDecoder> jwtDecoderProvider,
      DistributedRateLimiter distributedRateLimiter,
      @Value("${catnib.websocket.trust-forwarded-for:false}") boolean trustForwardedFor,
      @Value("${catnib.websocket.auth.cookie-name:" + DEFAULT_AUTH_COOKIE_NAME + "}")
          String authCookieName) {
    this(
        desktopRequestAuthStateProvider.getIfAvailable(),
        jwtDecoderProvider.getIfAvailable(),
        distributedRateLimiter,
        trustForwardedFor,
        authCookieName);
  }

  public WebSocketHandshakeInterceptor(
      @Nullable DesktopRequestAuthState desktopRequestAuthState,
      @Nullable JwtDecoder jwtDecoder,
      DistributedRateLimiter distributedRateLimiter,
      boolean trustForwardedFor,
      String authCookieName) {
    this.desktopRequestAuthState = desktopRequestAuthState;
    this.jwtDecoder = jwtDecoder;
    this.distributedRateLimiter = distributedRateLimiter;
    this.trustForwardedFor = trustForwardedFor;
    this.authCookieName = authCookieName;
  }

  @Override
  public boolean beforeHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler wsHandler,
      Map<String, Object> attributes) {
    HttpHeaders headers = request.getHeaders();
    String clientIp = extractClientIp(request, headers);
    attributes.put(CLIENT_IP_ATTR, clientIp);

    // SaaS mode: Extract real JWT claims from Authorization header
    String auth = headers.getFirst(HttpHeaders.AUTHORIZATION);
    if (StringUtils.hasText(auth)) {
      if (!auth.startsWith(BEARER_PREFIX)) {
        log.warn("Invalid Authorization header format for WebSocket handshake");
        return rejectUnauthorizedWithThrottle(response, clientIp);
      }
      if (jwtDecoder == null) {
        log.warn("JWT Authorization header present but no JwtDecoder configured");
        return rejectUnauthorizedWithThrottle(response, clientIp);
      }

      try {
        String token = auth.substring(BEARER_PREFIX.length());
        return authenticateJwt(token, clientIp, attributes, response);

      } catch (Exception e) {
        log.warn("Failed to validate JWT for WebSocket handshake: {}", e.getMessage());
        return rejectUnauthorizedWithThrottle(response, clientIp);
      }
    }

    // SaaS mode: JWT from auth cookie
    @Nullable String cookieToken = extractTokenFromCookies(headers);
    if (cookieToken != null) {
      if (jwtDecoder == null) {
        log.warn("JWT cookie present but no JwtDecoder configured");
        return rejectUnauthorizedWithThrottle(response, clientIp);
      }
      try {
        return authenticateJwt(cookieToken, clientIp, attributes, response);
      } catch (Exception e) {
        log.warn("Failed to validate JWT cookie for WebSocket handshake: {}", e.getMessage());
        return rejectUnauthorizedWithThrottle(response, clientIp);
      }
    }

    // Desktop mode: Check desktop auth header
    String desktopAuth = headers.getFirst(DESKTOP_AUTH_HEADER);
    if (desktopRequestAuthState != null) {
      @Nullable String expectedSecret = desktopRequestAuthState.getExpectedSecret();
      if (desktopAuth != null) {
        if (expectedSecret != null && !expectedSecret.equals(desktopAuth)) {
          log.warn("Invalid desktop auth secret");
          return rejectUnauthorizedWithThrottle(response, clientIp);
        }
        if (expectedSecret == null && !desktopRequestAuthState.isPermissiveMode()) {
          log.warn("Desktop WebSocket rejected before secret negotiation completed");
          return rejectUnauthorizedWithThrottle(response, clientIp);
        }
        return authenticateDesktop(attributes, response, "desktop secret");
      }

      if (expectedSecret == null && desktopRequestAuthState.isPermissiveMode()) {
        return authenticateDesktop(attributes, response, "desktop permissive mode");
      }
    }

    // SaaS mode: allow handshake without token but require STOMP CONNECT auth
    if (jwtDecoder != null && desktopRequestAuthState == null) {
      RateLimitDecision decision =
          distributedRateLimiter.tryConsume(
              RateLimitKey.forFallback(RateLimitScope.WS_HANDSHAKE_IP, clientIp, "/ws"), 1);
      if (!decision.allowed()) {
        return rejectRateLimited(response, decision);
      }
      attributes.put(AUTH_PENDING_ATTR, true);
      log.debug("WebSocket handshake allowed without token; awaiting STOMP CONNECT auth");
      return true;
    }

    // No valid auth - reject handshake
    log.warn("WebSocket handshake rejected: no valid authentication");
    return rejectUnauthorizedWithThrottle(response, clientIp);
  }

  @Override
  public void afterHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler wsHandler,
      @Nullable Exception exception) {
    // No-op
  }

  private boolean authenticateJwt(
      String token, String clientIp, Map<String, Object> attributes, ServerHttpResponse response) {
    if (jwtDecoder == null) {
      log.warn("JWT token provided but no JwtDecoder configured");
      return rejectUnauthorizedWithThrottle(response, clientIp);
    }

    Jwt jwt = jwtDecoder.decode(token);

    String tenantId = jwt.getClaimAsString(JwtClaims.TENANT_ID);
    String userId = jwt.getClaimAsString(JwtClaims.USER_ID);
    List<String> authorities = AuthorityMappings.fromJwtClaims(jwt);

    if (tenantId == null || userId == null || authorities.isEmpty()) {
      log.warn("JWT missing required claims (tenant_id, user_id)");
      return rejectUnauthorizedWithThrottle(response, clientIp);
    }

    RateLimitDecision decision =
        distributedRateLimiter.tryConsume(
            RateLimitKey.forUser(RateLimitScope.WS_HANDSHAKE, tenantId, userId, "/ws"), 1);
    if (!decision.allowed()) {
      return rejectRateLimited(response, decision);
    }

    attributes.put(TENANT_ID_ATTR, tenantId);
    attributes.put(USER_ID_ATTR, userId);
    attributes.put(AUTHORITIES_ATTR, authorities);
    attributes.remove(AUTH_PENDING_ATTR);
    log.debug("WebSocket authenticated via JWT: tenant={}, user={}", tenantId, userId);
    return true;
  }

  private @Nullable String extractTokenFromCookies(HttpHeaders headers) {
    List<String> cookieHeaders = headers.get(HttpHeaders.COOKIE);
    if (cookieHeaders == null || cookieHeaders.isEmpty()) {
      return null;
    }

    for (String header : cookieHeaders) {
      if (!StringUtils.hasText(header)) {
        continue;
      }
      int start = 0;
      int length = header.length();
      while (start < length) {
        int end = header.indexOf(';', start);
        if (end < 0) {
          end = length;
        }
        String cookie = header.substring(start, end).trim();
        int equalsIndex = cookie.indexOf('=');
        if (equalsIndex > 0) {
          String name = cookie.substring(0, equalsIndex).trim();
          if (authCookieName.equals(name)) {
            String value = cookie.substring(equalsIndex + 1).trim();
            return StringUtils.hasText(value) ? value : null;
          }
        }
        start = end + 1;
      }
    }

    return null;
  }

  private boolean rejectUnauthorized(ServerHttpResponse response) {
    response.setStatusCode(HttpStatus.UNAUTHORIZED);
    return false;
  }

  private boolean rejectUnauthorizedWithThrottle(ServerHttpResponse response, String clientIp) {
    RateLimitDecision decision =
        distributedRateLimiter.tryConsume(
            RateLimitKey.forFallback(RateLimitScope.WS_HANDSHAKE_AUTH_FAILURE, clientIp, "/ws"), 1);
    if (!decision.allowed()) {
      return rejectRateLimited(response, decision);
    }
    return rejectUnauthorized(response);
  }

  private boolean rejectRateLimited(ServerHttpResponse response, RateLimitDecision decision) {
    response.setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
    Duration retryAfter = decision.retryAfter();
    if (retryAfter != null) {
      response.getHeaders().set("Retry-After", Long.toString(Math.max(1L, retryAfter.toSeconds())));
    }
    return false;
  }

  private String extractClientIp(ServerHttpRequest request, HttpHeaders headers) {
    if (trustForwardedFor) {
      String forwardedFor = headers.getFirst("X-Forwarded-For");
      if (StringUtils.hasText(forwardedFor)) {
        int commaIndex = forwardedFor.indexOf(',');
        return commaIndex > 0 ? forwardedFor.substring(0, commaIndex).trim() : forwardedFor.trim();
      }
    }
    if (request.getRemoteAddress() != null && request.getRemoteAddress().getAddress() != null) {
      return request.getRemoteAddress().getAddress().getHostAddress();
    }
    return "unknown";
  }

  private boolean authenticateDesktop(
      Map<String, Object> attributes, ServerHttpResponse response, String modeLabel) {
    RateLimitDecision decision =
        distributedRateLimiter.tryConsume(
            RateLimitKey.forUser(
                RateLimitScope.WS_HANDSHAKE,
                TenantIds.DEFAULT_TENANT.toString(),
                UserIds.DEFAULT_USER.toString(),
                "/ws"),
            1);
    if (!decision.allowed()) {
      return rejectRateLimited(response, decision);
    }
    attributes.put(USER_ID_ATTR, UserIds.DEFAULT_USER.toString());
    attributes.put(TENANT_ID_ATTR, TenantIds.DEFAULT_TENANT.toString());
    attributes.put(
        AUTHORITIES_ATTR,
        List.of(Authorities.SCOPE_READ, Authorities.SCOPE_WRITE, Authorities.SCOPE_ADMIN));
    log.debug("WebSocket authenticated via {}", modeLabel);
    return true;
  }
}
