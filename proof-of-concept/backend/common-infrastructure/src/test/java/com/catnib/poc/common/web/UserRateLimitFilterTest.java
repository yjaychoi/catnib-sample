package com.catnib.poc.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.common.ratelimit.DistributedRateLimiter;
import com.catnib.poc.common.ratelimit.RateLimitDecision;
import com.catnib.poc.common.ratelimit.RateLimitErrorCodes;
import com.catnib.poc.common.ratelimit.RateLimitKey;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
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

/** Unit tests for {@link UserRateLimitFilter}. */
@SuppressWarnings("NullAway.Init")
class UserRateLimitFilterTest {

  private DistributedRateLimiter limiter;
  private UserRateLimitFilter filter;

  @BeforeEach
  void setUp() {
    limiter = mock(DistributedRateLimiter.class);
    ObjectMapper objectMapper = new ObjectMapper();
    objectMapper.registerModule(new JavaTimeModule());
    filter = new UserRateLimitFilter(limiter, objectMapper);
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

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/projects");
    MockHttpServletResponse response = new MockHttpServletResponse();
    jakarta.servlet.FilterChain chain = mock(jakarta.servlet.FilterChain.class);

    filter.doFilter(request, response, chain);

    verify(chain).doFilter(request, response);
    assertThat(response.getStatus()).isEqualTo(200);
  }

  @Test
  void rejectsAuthenticatedRequestWhenRateLimited() throws Exception {
    setJwtAuth("11111111-1111-1111-1111-111111111111", "22222222-2222-2222-2222-222222222222");
    when(limiter.tryConsume(any(RateLimitKey.class), eq(1)))
        .thenReturn(RateLimitDecision.deny(0, Duration.ofSeconds(3)));

    MockHttpServletRequest request =
        new MockHttpServletRequest("POST", "/api/translation-memories");
    MockHttpServletResponse response = new MockHttpServletResponse();
    jakarta.servlet.FilterChain chain = mock(jakarta.servlet.FilterChain.class);

    filter.doFilter(request, response, chain);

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
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/health");
    MockHttpServletResponse response = new MockHttpServletResponse();
    jakarta.servlet.FilterChain chain = mock(jakarta.servlet.FilterChain.class);

    filter.doFilter(request, response, chain);

    verify(chain).doFilter(request, response);
  }

  @Test
  void bypassesAnonymousRequests() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/projects");
    MockHttpServletResponse response = new MockHttpServletResponse();
    jakarta.servlet.FilterChain chain = mock(jakarta.servlet.FilterChain.class);

    filter.doFilter(request, response, chain);

    verify(chain).doFilter(request, response);
  }

  @Test
  void usesMethodOnlyLimiterRouteKeyAcrossPathVariants() throws Exception {
    setJwtAuth("11111111-1111-1111-1111-111111111111", "22222222-2222-2222-2222-222222222222");
    when(limiter.tryConsume(any(RateLimitKey.class), eq(1)))
        .thenReturn(RateLimitDecision.allow(100));

    jakarta.servlet.FilterChain chain = mock(jakarta.servlet.FilterChain.class);
    MockHttpServletRequest firstRequest = new MockHttpServletRequest("GET", "/api/projects/alpha");
    MockHttpServletResponse firstResponse = new MockHttpServletResponse();
    MockHttpServletRequest secondRequest = new MockHttpServletRequest("GET", "/api/projects/beta");
    MockHttpServletResponse secondResponse = new MockHttpServletResponse();

    filter.doFilter(firstRequest, firstResponse, chain);
    filter.doFilter(secondRequest, secondResponse, chain);

    ArgumentCaptor<RateLimitKey> keyCaptor = ArgumentCaptor.forClass(RateLimitKey.class);
    verify(limiter, times(2)).tryConsume(keyCaptor.capture(), eq(1));
    List<RateLimitKey> keys = keyCaptor.getAllValues();
    assertThat(keys.get(0).routeKey()).isEqualTo("GET");
    assertThat(keys.get(1).routeKey()).isEqualTo("GET");
    assertThat(keys.get(0).storageKey()).isEqualTo(keys.get(1).storageKey());
  }

  @Test
  void separatesLimiterBucketsByHttpMethod() throws Exception {
    setJwtAuth("11111111-1111-1111-1111-111111111111", "22222222-2222-2222-2222-222222222222");
    when(limiter.tryConsume(any(RateLimitKey.class), eq(1)))
        .thenReturn(RateLimitDecision.allow(100));

    jakarta.servlet.FilterChain chain = mock(jakarta.servlet.FilterChain.class);
    MockHttpServletRequest getRequest = new MockHttpServletRequest("GET", "/api/projects/1");
    MockHttpServletResponse getResponse = new MockHttpServletResponse();
    MockHttpServletRequest postRequest = new MockHttpServletRequest("POST", "/api/projects/1");
    MockHttpServletResponse postResponse = new MockHttpServletResponse();

    filter.doFilter(getRequest, getResponse, chain);
    filter.doFilter(postRequest, postResponse, chain);

    ArgumentCaptor<RateLimitKey> keyCaptor = ArgumentCaptor.forClass(RateLimitKey.class);
    verify(limiter, times(2)).tryConsume(keyCaptor.capture(), eq(1));
    List<RateLimitKey> keys = keyCaptor.getAllValues();
    assertThat(keys.get(0).routeKey()).isEqualTo("GET");
    assertThat(keys.get(1).routeKey()).isEqualTo("POST");
    assertThat(keys.get(0).storageKey()).isNotEqualTo(keys.get(1).storageKey());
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
}
