package com.catnib.poc.desktop;

import com.catnib.poc.desktop.security.DesktopSecurityFilter;
import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.reactive.server.WebTestClient;

@BaseDesktopIntegrationTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "catnib.desktop.auth.mode=STRICT",
      "catnib.desktop.secret-negotiation.enabled=false"
    })
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class MultipartBlobTransferEndpointAbsenceTest {

  private static final String DESKTOP_SECRET =
      "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

  @LocalServerPort private int port;

  @Autowired private DesktopSecurityFilter desktopSecurityFilter;

  private WebTestClient webTestClient;

  @BeforeEach
  void setUp() {
    desktopSecurityFilter.setExpectedSecret(DESKTOP_SECRET);
    webTestClient =
        WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + port)
            .defaultHeader("X-Catnib-Desktop-Auth", DESKTOP_SECRET)
            .build();
  }

  @Test
  void desktopMultipartBlobTransferEndpointsRemainAbsent() {
    UUID projectId = UUID.randomUUID();
    assertMultipartRouteAbsent(
        projectId,
        "/multipart/create",
        """
        {
          "blobPath": "artifacts/report.txt",
          "contentType": "text/plain"
        }
        """);
    assertMultipartRouteAbsent(
        projectId,
        "/multipart/bind",
        """
        {
          "sessionToken": "session-token",
          "uploadId": "upload-id"
        }
        """);
    assertMultipartRouteAbsent(
        projectId,
        "/multipart/parts",
        """
        {
          "sessionToken": "session-token",
          "partNumber": 1
        }
        """);
    assertMultipartRouteAbsent(
        projectId,
        "/multipart/complete",
        """
        {
          "sessionToken": "session-token",
          "parts": [
            {
              "partNumber": 1,
              "etag": "\\"etag-1\\""
            }
          ]
        }
        """);
    assertMultipartRouteAbsent(
        projectId,
        "/multipart/abort",
        """
        {
          "sessionToken": "session-token"
        }
        """);
  }

  private void assertMultipartRouteAbsent(UUID projectId, String pathSuffix, String requestBody) {
    webTestClient
        .post()
        .uri("/api/projects/{projectId}/blob-transfers" + pathSuffix, projectId)
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(requestBody)
        .exchange()
        .expectStatus()
        .isNotFound();
  }
}
