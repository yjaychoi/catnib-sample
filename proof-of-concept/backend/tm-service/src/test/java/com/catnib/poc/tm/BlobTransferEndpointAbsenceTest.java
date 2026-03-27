package com.catnib.poc.tm;

import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

@BaseSpringBootNoKafkaTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    classes = TmServiceApplication.class)
@AutoConfigureTestRestTemplate
class BlobTransferEndpointAbsenceTest extends AbstractTmPostgresTest {

  @Autowired private TestRestTemplate restTemplate;

  @Test
  void blobTransferEndpointsRemainAbsentFromTmService() {
    HttpHeaders headers = new HttpHeaders();
    headers.setBearerAuth("tm-test-token");
    headers.setContentType(MediaType.APPLICATION_JSON);

    ResponseEntity<String> response =
        restTemplate.postForEntity(
            "/api/projects/{projectId}/blob-transfers/upload",
            new HttpEntity<>(
                """
                {
                  "blobPath": "artifacts/report.txt",
                  "contentType": "text/plain",
                  "contentLength": 10
                }
                """,
                headers),
            String.class,
            UUID.randomUUID());

    org.assertj.core.api.Assertions.assertThat(response.getStatusCode().value()).isEqualTo(404);
  }
}
