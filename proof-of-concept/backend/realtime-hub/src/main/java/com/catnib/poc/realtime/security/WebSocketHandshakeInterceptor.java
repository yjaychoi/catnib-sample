package com.catnib.poc.realtime.security;

import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.UserIds;
import com.catnib.poc.common.security.DesktopSecurityFilter;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * Validates authentication at WebSocket handshake time.
 *
 * <p>Extracts user and tenant IDs from the authentication context and stores them in WebSocket
 * session attributes for later use by the channel interceptor.
 *
 * <p><strong>SaaS Mode:</strong> Validates JWT from the Authorization header (injected by Traefik)
 * and extracts tenant_id and user_id claims.
 *
 * <p><strong>Desktop Mode:</strong> Validates the X-Catnib-Desktop-Auth header against the expected
 * secret from {@link DesktopSecurityFilter}.
 */
@Component
public class WebSocketHandshakeInterceptor implements HandshakeInterceptor {

  private static final Logger log = LoggerFactory.getLogger(WebSocketHandshakeInterceptor.class);

  public static final String USER_ID_ATTR = "userId";
  public static final String TENANT_ID_ATTR = "tenantId";

  @Autowired(required = false)
  private @Nullable DesktopSecurityFilter desktopSecurityFilter;

  @Autowired(required = false)
  private @Nullable JwtDecoder jwtDecoder;

  @Override
  public boolean beforeHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler wsHandler,
      Map<String, Object> attributes) {
    // SaaS mode: Extract real JWT claims
    String auth = request.getHeaders().getFirst("Authorization");
    if (auth != null && auth.startsWith("Bearer ")) {
      if (jwtDecoder == null) {
        log.warn("JWT Authorization header present but no JwtDecoder configured");
        return false;
      }

      try {
        String token = auth.substring(7); // Remove "Bearer " prefix
        Jwt jwt = jwtDecoder.decode(token);

        // Extract required claims
        String tenantId = jwt.getClaimAsString("tenant_id");
        String userId = jwt.getClaimAsString("user_id");

        if (tenantId == null || userId == null) {
          log.warn("JWT missing required claims (tenant_id, user_id)");
          return false;
        }

        attributes.put(TENANT_ID_ATTR, tenantId);
        attributes.put(USER_ID_ATTR, userId);
        log.debug("WebSocket authenticated via JWT: tenant={}, user={}", tenantId, userId);
        return true;

      } catch (Exception e) {
        log.warn("Failed to validate JWT for WebSocket handshake: {}", e.getMessage());
        return false;
      }
    }

    // Desktop mode: Check desktop auth header
    String desktopAuth = request.getHeaders().getFirst("X-Catnib-Desktop-Auth");
    if (desktopAuth != null) {
      // Validate desktop secret if filter is available
      if (desktopSecurityFilter != null) {
        String expectedSecret = desktopSecurityFilter.getExpectedSecret();
        // If secret is set, validate it; if null (dev mode), allow any value
        if (expectedSecret != null && !expectedSecret.equals(desktopAuth)) {
          log.warn("Invalid desktop auth secret");
          return false;
        }
      }
      // Desktop mode - use default tenant/user
      attributes.put(USER_ID_ATTR, UserIds.DEFAULT_USER.toString());
      attributes.put(TENANT_ID_ATTR, TenantIds.DEFAULT_TENANT.toString());
      log.debug("WebSocket authenticated via desktop secret");
      return true;
    }

    // Desktop development mode: if no secret was negotiated, allow without headers
    // This mirrors DesktopSecurityFilter behavior for REST requests
    if (desktopSecurityFilter != null && desktopSecurityFilter.getExpectedSecret() == null) {
      attributes.put(USER_ID_ATTR, UserIds.DEFAULT_USER.toString());
      attributes.put(TENANT_ID_ATTR, TenantIds.DEFAULT_TENANT.toString());
      log.debug("WebSocket authenticated via desktop dev mode");
      return true;
    }

    // No valid auth - reject handshake
    log.warn("WebSocket handshake rejected: no valid authentication");
    return false;
  }

  @Override
  public void afterHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler wsHandler,
      @Nullable Exception exception) {
    // No-op
  }
}
