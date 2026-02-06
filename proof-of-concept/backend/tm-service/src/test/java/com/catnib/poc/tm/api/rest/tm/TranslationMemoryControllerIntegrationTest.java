package com.catnib.poc.tm.api.rest.tm;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.test.BaseSpringBootTest;
import com.catnib.poc.common.test.SecurityTestUtils;
import com.catnib.poc.tm.AbstractTmPostgresTest;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.annotation.DirtiesContext;

@BaseSpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@DisplayName("TranslationMemory Controllers - PostgreSQL")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class TranslationMemoryControllerIntegrationTest extends AbstractTmPostgresTest {

  @Autowired TestRestTemplate restTemplate;
  @Autowired TranslationMemoryRepository tmRepository;

  @Test
  @DisplayName("POST /translation-memories should create a TM")
  void shouldCreateTranslationMemory() {
    tmRepository.deleteAll();

    String json =
        """
        {
          "name": "TM create integration",
          "sourceLang": "en-US",
          "targetLangs": ["ko-KR", "ja-JP"]
        }
        """;

    HttpEntity<String> request = new HttpEntity<>(json, SecurityTestUtils.createAuthHeaders());

    ResponseEntity<TranslationMemorySummary> response =
        restTemplate.postForEntity(
            "/api/translation-memories", request, TranslationMemorySummary.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    assertThat(response.getBody()).isNotNull();
    assertThat(Objects.requireNonNull(response.getBody()).name())
        .isEqualTo("TM create integration");
    assertThat(tmRepository.count()).isEqualTo(1L);
  }
}
