package com.catnib.poc.common.web;

import com.catnib.poc.common.ratelimit.DistributedRateLimiter;
import com.catnib.poc.common.ratelimit.RateLimitDecision;
import com.catnib.poc.common.ratelimit.RateLimitErrorCodes;
import com.catnib.poc.common.ratelimit.RateLimitKey;
import com.catnib.poc.common.ratelimit.RateLimitScopes;
import com.catnib.poc.common.security.PrincipalIdsExtractor;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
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
import org.springframework.web.filter.OncePerRequestFilter;

/** Applies always-on per-user API rate limits after authentication. */
@Component
public class UserRateLimitFilter extends OncePerRequestFilter {

  private final DistributedRateLimiter distributedRateLimiter;
  private final ObjectMapper objectMapper;

  public UserRateLimitFilter(
      DistributedRateLimiter distributedRateLimiter, ObjectMapper objectMapper) {
    this.distributedRateLimiter = distributedRateLimiter;
    this.objectMapper = objectMapper;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String path = request.getRequestURI();
    return path.startsWith("/actuator/")
        || path.startsWith("/v3/api-docs")
        || path.startsWith("/swagger-ui/")
        || path.equals("/swagger-ui.html");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null
        || !authentication.isAuthenticated()
        || authentication instanceof AnonymousAuthenticationToken) {
      filterChain.doFilter(request, response);
      return;
    }

    String tenantId = nullToEmpty(PrincipalIdsExtractor.tenantId(authentication));
    String userId = nullToEmpty(PrincipalIdsExtractor.userId(authentication));
    if (tenantId.isEmpty() || userId.isEmpty()) {
      filterChain.doFilter(request, response);
      return;
    }

    String routeKey = request.getMethod() + ":" + request.getRequestURI();
    RateLimitDecision decision =
        distributedRateLimiter.tryConsume(
            RateLimitKey.forUser(RateLimitScopes.API, tenantId, userId, routeKey), 1);
    if (decision.allowed()) {
      filterChain.doFilter(request, response);
      return;
    }

    writeRateLimitExceeded(response, decision.retryAfter());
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
