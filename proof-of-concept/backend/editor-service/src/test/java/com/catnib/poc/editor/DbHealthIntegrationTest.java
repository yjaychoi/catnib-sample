package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.test.BaseSpringBootTest;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.web.reactive.server.WebTestClient;

@BaseSpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class DbHealthIntegrationTest extends AbstractEditorPostgresTest {

  @LocalServerPort private int port;

  private WebTestClient webTestClient;

  @BeforeEach
  void setUp() {
    webTestClient =
        WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + port)
            .responseTimeout(Duration.ofSeconds(20))
            .build();
  }

  @Test
  void healthEndpointReportsDbUpUnderRls() {
    String body =
        webTestClient
            .get()
            .uri("/actuator/health")
            .headers(headers -> headers.setBearerAuth("db-health-test-token"))
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String.class)
            .returnResult()
            .getResponseBody();

    assertThat(body)
        .contains("\"status\":\"UP\"")
        .contains("\"liveness\"")
        .contains("\"readiness\"");
  }
}
