package com.catnib.poc.realtime;

import com.catnib.poc.platform.event.EventBus;
import com.catnib.poc.platform.test.BaseSpringBootTest;
import com.catnib.poc.platform.test.OpenApiProbeTestConfiguration;
import com.catnib.poc.platform.test.OpenApiPublicContractAssertions;
import com.catnib.poc.platform.test.OpenApiRequestContextProbe;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

@BaseSpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {"spring.main.lazy-initialization=true", "catnib.cache.redis.enabled=false"})
@Import(OpenApiProbeTestConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class OpenApiIntegrationTest {

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private EventBus eventBus;

  @Autowired private OpenApiRequestContextProbe openApiRequestContextProbe;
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
  void openApiContractRemainsPublicAndUnprivileged() {
    OpenApiPublicContractAssertions.assertPublicAndUnprivilegedContract(
        webTestClient, openApiRequestContextProbe, "/realtime");
  }
}
