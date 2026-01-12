package com.catnib.poc.realtime.security;

import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.UserIds;
import com.catnib.poc.common.security.DesktopSecurityFilter;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * Validates authentication at WebSocket handshake time.
 *
 * <p>Extracts user and tenant IDs from the authentication context and stores them in WebSocket
 * session attributes for later use by the channel interceptor.
 *
 * <p>For desktop mode, validates the X-Catnib-Desktop-Auth header against the expected secret from
 * {@link DesktopSecurityFilter}.
 *
 * <p>TODO(auth): Once real JWT validation is in place, extract claims from the validated token.
 * Currently uses default IDs from the temporary JWT.
 */
@Component
public class WebSocketHandshakeInterceptor implements HandshakeInterceptor {

  public static final String USER_ID_ATTR = "userId";
  public static final String TENANT_ID_ATTR = "tenantId";

  @Autowired(required = false)
  private @Nullable DesktopSecurityFilter desktopSecurityFilter;

  @Override
  public boolean beforeHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler wsHandler,
      Map<String, Object> attributes) {
    // Check JWT auth header (injected by Traefik in SaaS mode)
    String auth = request.getHeaders().getFirst("Authorization");
    if (auth != null && auth.startsWith("Bearer ")) {
      // TODO(auth): Validate JWT and extract real claims
      // For now, use default IDs from the temporary JWT
      attributes.put(USER_ID_ATTR, UserIds.DEFAULT_USER.toString());
      attributes.put(TENANT_ID_ATTR, TenantIds.DEFAULT_TENANT.toString());
      return true;
    }

    // Check desktop auth header
    String desktopAuth = request.getHeaders().getFirst("X-Catnib-Desktop-Auth");
    if (desktopAuth != null) {
      // Validate desktop secret if filter is available
      if (desktopSecurityFilter != null) {
        String expectedSecret = desktopSecurityFilter.getExpectedSecret();
        // If secret is set, validate it; if null (dev mode), allow any value
        if (expectedSecret != null && !expectedSecret.equals(desktopAuth)) {
          return false; // Reject - invalid secret
        }
      }
      // Desktop mode - use default tenant/user
      attributes.put(USER_ID_ATTR, UserIds.DEFAULT_USER.toString());
      attributes.put(TENANT_ID_ATTR, TenantIds.DEFAULT_TENANT.toString());
      return true;
    }

    // Desktop development mode: if no secret was negotiated, allow without headers
    // This mirrors DesktopSecurityFilter behavior for REST requests
    if (desktopSecurityFilter != null && desktopSecurityFilter.getExpectedSecret() == null) {
      attributes.put(USER_ID_ATTR, UserIds.DEFAULT_USER.toString());
      attributes.put(TENANT_ID_ATTR, TenantIds.DEFAULT_TENANT.toString());
      return true;
    }

    // No valid auth - reject handshake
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
