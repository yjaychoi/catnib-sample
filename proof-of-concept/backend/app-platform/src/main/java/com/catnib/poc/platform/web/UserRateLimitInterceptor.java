package com.catnib.poc.platform.web;

import com.catnib.poc.platform.ratelimit.DistributedRateLimiter;
import com.catnib.poc.platform.ratelimit.RateLimitDecision;
import com.catnib.poc.platform.ratelimit.RateLimitErrorCodes;
import com.catnib.poc.platform.ratelimit.RateLimitKey;
import com.catnib.poc.platform.ratelimit.RateLimitScope;
import com.catnib.poc.platform.security.PrincipalIdsExtractor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import tools.jackson.databind.ObjectMapper;

/** Applies always-on per-user REST rate limits after MVC route resolution. */
@Component
public class UserRateLimitInterceptor implements HandlerInterceptor {

  private final DistributedRateLimiter distributedRateLimiter;
  private final ObjectMapper objectMapper;
  private final UserRateLimitRouteKeyResolver routeKeyResolver;

  public UserRateLimitInterceptor(
      DistributedRateLimiter distributedRateLimiter,
      ObjectMapper objectMapper,
      UserRateLimitRouteKeyResolver routeKeyResolver) {
    this.distributedRateLimiter = distributedRateLimiter;
    this.objectMapper = objectMapper;
    this.routeKeyResolver = routeKeyResolver;
  }

  @Override
  public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
      throws IOException {
    if (shouldSkip(request)) {
      return true;
    }

    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null
        || !authentication.isAuthenticated()
        || authentication instanceof AnonymousAuthenticationToken) {
      return true;
    }

    String tenantId = nullToEmpty(PrincipalIdsExtractor.tenantId(authentication));
    String userId = nullToEmpty(PrincipalIdsExtractor.userId(authentication));
    if (tenantId.isEmpty() || userId.isEmpty()) {
      return true;
    }

    RateLimitDecision decision =
        distributedRateLimiter.tryConsume(
            RateLimitKey.forUser(
                RateLimitScope.API, tenantId, userId, routeKeyResolver.resolve(request, handler)),
            1);
    if (decision.allowed()) {
      return true;
    }

    writeRateLimitExceeded(response, decision.retryAfter());
    return false;
  }

  private boolean shouldSkip(HttpServletRequest request) {
    String path = request.getRequestURI();
    return path.startsWith("/actuator/")
        || path.startsWith("/v3/api-docs")
        || path.startsWith("/swagger-ui/")
        || path.equals("/swagger-ui.html");
  }

  private String nullToEmpty(@Nullable Object value) {
    return value == null ? "" : value.toString();
  }

  private void writeRateLimitExceeded(HttpServletResponse response, @Nullable Duration retryAfter)
      throws IOException {
    if (response.isCommitted()) {
      return;
    }

    response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    if (retryAfter != null) {
      long retryAfterSeconds = Math.max(1L, retryAfter.toSeconds());
      response.setHeader("Retry-After", Long.toString(retryAfterSeconds));
    }
    ErrorResponse error =
        ErrorResponse.of(
            RateLimitErrorCodes.RATE_LIMIT_EXCEEDED, "Rate limit exceeded. Please retry later.");
    objectMapper.writeValue(response.getOutputStream(), error);
  }
}
