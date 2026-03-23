package com.catnib.poc.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.common.ratelimit.DistributedRateLimiter;
import com.catnib.poc.common.ratelimit.RateLimitDecision;
import com.catnib.poc.common.ratelimit.RateLimitErrorCodes;
import com.catnib.poc.common.ratelimit.RateLimitKey;
import com.catnib.poc.common.ratelimit.RateLimitScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

/** Unit tests for {@link UserRateLimitInterceptor}. */
@SuppressWarnings("NullAway.Init")
class UserRateLimitInterceptorTest {

  private DistributedRateLimiter limiter;
  private UserRateLimitInterceptor interceptor;
  private HandlerMethod handlerMethod;

  @BeforeEach
  void setUp() throws NoSuchMethodException {
    limiter = mock(DistributedRateLimiter.class);
    ObjectMapper objectMapper = new ObjectMapper();
    objectMapper.registerModule(new JavaTimeModule());
    interceptor =
        new UserRateLimitInterceptor(limiter, objectMapper, new UserRateLimitRouteKeyResolver());
    handlerMethod =
        new HandlerMethod(new TestController(), TestController.class.getDeclaredMethod("getById"));
  }

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void allowsAuthenticatedRequestWithinLimit() throws Exception {
    setJwtAuth("11111111-1111-1111-1111-111111111111", "22222222-2222-2222-2222-222222222222");
    when(limiter.tryConsume(any(RateLimitKey.class), eq(1)))
        .thenReturn(RateLimitDecision.allow(10));

    MockHttpServletRequest request = request("GET", "/api/projects");
    request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/projects");
    MockHttpServletResponse response = new MockHttpServletResponse();

    boolean handled = interceptor.preHandle(request, response, handlerMethod);

    assertThat(handled).isTrue();
    assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_OK);
  }

  @Test
  void rejectsAuthenticatedRequestWhenRateLimited() throws Exception {
    setJwtAuth("11111111-1111-1111-1111-111111111111", "22222222-2222-2222-2222-222222222222");
    when(limiter.tryConsume(any(RateLimitKey.class), eq(1)))
        .thenReturn(RateLimitDecision.deny(0, Duration.ofSeconds(3)));

    MockHttpServletRequest request = request("POST", "/api/translation-memories");
    request.setAttribute(
        HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/translation-memories");
    MockHttpServletResponse response = new MockHttpServletResponse();

    boolean handled = interceptor.preHandle(request, response, handlerMethod);

    assertThat(handled).isFalse();
    assertThat(response.getStatus()).isEqualTo(429);
    assertThat(response.getHeader("Retry-After")).isEqualTo("3");
    assertThat(response.getContentType()).startsWith("application/json");

    ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    ErrorResponse body =
        objectMapper.readValue(response.getContentAsByteArray(), ErrorResponse.class);
    assertThat(body.code()).isEqualTo(RateLimitErrorCodes.RATE_LIMIT_EXCEEDED);
  }

  @Test
  void skipsOpenApiAndActuatorRoutes() throws Exception {
    setJwtAuth("11111111-1111-1111-1111-111111111111", "22222222-2222-2222-2222-222222222222");

    MockHttpServletRequest actuatorRequest = request("GET", "/actuator/health");
    MockHttpServletRequest openApiRequest = request("GET", "/v3/api-docs");
    MockHttpServletResponse response = new MockHttpServletResponse();

    assertThat(interceptor.preHandle(actuatorRequest, response, handlerMethod)).isTrue();
    assertThat(interceptor.preHandle(openApiRequest, response, handlerMethod)).isTrue();

    verify(limiter, never()).tryConsume(any(RateLimitKey.class), eq(1));
  }

  @Test
  void bypassesAnonymousRequests() throws Exception {
    MockHttpServletRequest request = request("GET", "/api/projects");
    MockHttpServletResponse response = new MockHttpServletResponse();

    assertThat(interceptor.preHandle(request, response, handlerMethod)).isTrue();

    verify(limiter, never()).tryConsume(any(RateLimitKey.class), eq(1));
  }

  @Test
  void usesMvcPatternRouteKeyWhenBestMatchingPatternIsAvailable() throws Exception {
    setJwtAuth("11111111-1111-1111-1111-111111111111", "22222222-2222-2222-2222-222222222222");
    when(limiter.tryConsume(any(RateLimitKey.class), eq(1)))
        .thenReturn(RateLimitDecision.allow(100));

    MockHttpServletRequest request = request("GET", "/api/projects/alpha");
    request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/projects/{id}");
    MockHttpServletResponse response = new MockHttpServletResponse();

    interceptor.preHandle(request, response, handlerMethod);

    ArgumentCaptor<RateLimitKey> keyCaptor = ArgumentCaptor.forClass(RateLimitKey.class);
    verify(limiter).tryConsume(keyCaptor.capture(), eq(1));
    assertThat(keyCaptor.getValue().scope()).isEqualTo(RateLimitScope.API);
    assertThat(keyCaptor.getValue().routeKey()).isEqualTo("GET:/api/projects/{id}");
  }

  @Test
  void fallsBackToControllerMethodIdentityWhenPatternMetadataIsMissing() throws Exception {
    setJwtAuth("11111111-1111-1111-1111-111111111111", "22222222-2222-2222-2222-222222222222");
    when(limiter.tryConsume(any(RateLimitKey.class), eq(1)))
        .thenReturn(RateLimitDecision.allow(100));

    MockHttpServletRequest request = request("GET", "/api/projects/alpha");
    MockHttpServletResponse response = new MockHttpServletResponse();

    interceptor.preHandle(request, response, handlerMethod);

    ArgumentCaptor<RateLimitKey> keyCaptor = ArgumentCaptor.forClass(RateLimitKey.class);
    verify(limiter).tryConsume(keyCaptor.capture(), eq(1));
    assertThat(keyCaptor.getValue().routeKey()).isEqualTo("GET:TestController#getById");
  }

  private MockHttpServletRequest request(String method, String uri) {
    return new MockHttpServletRequest(method, uri);
  }

  private void setJwtAuth(String tenantId, String userId) {
    Jwt jwt =
        Jwt.withTokenValue("token")
            .header("alg", "none")
            .claims(claims -> claims.putAll(Map.of("tenant_id", tenantId, "user_id", userId)))
            .build();
    SecurityContextHolder.getContext()
        .setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
  }

  static class TestController {
    @SuppressWarnings("unused")
    public void getById() {}
  }
}
