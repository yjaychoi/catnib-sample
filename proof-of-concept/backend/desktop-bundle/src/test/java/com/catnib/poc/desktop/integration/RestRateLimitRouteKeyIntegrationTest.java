package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import com.catnib.poc.platform.ratelimit.DistributedRateLimiter;
import com.catnib.poc.platform.ratelimit.RateLimitDecision;
import com.catnib.poc.platform.ratelimit.RateLimitKey;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

@BaseDesktopIntegrationTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(RestRateLimitRouteKeyIntegrationTest.TestConfig.class)
class RestRateLimitRouteKeyIntegrationTest {

  @LocalServerPort private int port;

  @Autowired private CapturingDistributedRateLimiter rateLimiter;

  private WebTestClient webClient;

  @BeforeEach
  void setUp() {
    webClient = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    rateLimiter.clear();
  }

  @Test
  void pathVariablesShareTemplateBucket() {
    webClient
        .get()
        .uri("/api/projects/11111111-1111-1111-1111-111111111111")
        .exchange()
        .expectStatus()
        .isNotFound();
    webClient
        .get()
        .uri("/api/projects/22222222-2222-2222-2222-222222222222")
        .exchange()
        .expectStatus()
        .isNotFound();

    assertThat(rateLimiter.capturedKeys())
        .extracting(RateLimitKey::routeKey)
        .containsExactly("GET:/api/projects/{id}", "GET:/api/projects/{id}");
  }

  @Test
  void differentTemplatesDoNotShareBuckets() {
    webClient.get().uri("/api/projects").exchange().expectStatus().isOk();
    webClient.get().uri("/api/translation-memories").exchange().expectStatus().isOk();

    assertThat(rateLimiter.capturedKeys())
        .extracting(RateLimitKey::routeKey)
        .containsExactly("GET:/api/projects", "GET:/api/translation-memories");
  }

  @Test
  void sameTemplateDifferentMethodsUseDifferentBuckets() {
    webClient.get().uri("/api/projects").exchange().expectStatus().isOk();
    webClient
        .post()
        .uri("/api/projects")
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{\"name\":\"Rate-limit integration project\"}")
        .exchange()
        .expectStatus()
        .isCreated();

    assertThat(rateLimiter.capturedKeys())
        .extracting(RateLimitKey::routeKey)
        .containsExactly("GET:/api/projects", "POST:/api/projects");
  }

  @Test
  void openApiAndActuatorRoutesRemainExcluded() {
    webClient.get().uri("/actuator/health").exchange().expectStatus().isOk();
    webClient.get().uri("/v3/api-docs").exchange().expectStatus().isOk();

    assertThat(rateLimiter.capturedKeys()).isEmpty();
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class TestConfig {

    @Bean
    @Primary
    CapturingDistributedRateLimiter capturingDistributedRateLimiter() {
      return new CapturingDistributedRateLimiter();
    }
  }

  static final class CapturingDistributedRateLimiter implements DistributedRateLimiter {

    private final List<RateLimitKey> capturedKeys = new ArrayList<>();

    @Override
    public synchronized RateLimitDecision tryConsume(RateLimitKey key, int cost) {
      capturedKeys.add(key);
      return RateLimitDecision.allow(100);
    }

    synchronized void clear() {
      capturedKeys.clear();
    }

    synchronized List<RateLimitKey> capturedKeys() {
      return List.copyOf(capturedKeys);
    }
  }
}
