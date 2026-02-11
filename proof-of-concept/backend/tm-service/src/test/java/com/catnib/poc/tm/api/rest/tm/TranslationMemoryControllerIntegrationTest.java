package com.catnib.poc.tm.api.rest.tm;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.test.BaseSpringBootTest;
import com.catnib.poc.common.test.SecurityTestUtils;
import com.catnib.poc.common.web.ErrorResponse;
import com.catnib.poc.tm.AbstractTmPostgresTest;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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

    HttpEntity<String> request = new HttpEntity<>(json, jsonHeaders());

    ResponseEntity<TranslationMemorySummary> response =
        restTemplate.postForEntity(
            "/api/translation-memories", request, TranslationMemorySummary.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    assertThat(response.getBody()).isNotNull();
    assertThat(Objects.requireNonNull(response.getBody()).name())
        .isEqualTo("TM create integration");
    assertThat(tmRepository.count()).isEqualTo(1L);
  }

  @Test
  @DisplayName("POST /translation-memories should canonicalize persisted language tags")
  void shouldCanonicalizePersistedLanguageTags() {
    tmRepository.deleteAll();

    String json =
        """
        {
          "name": "TM canonicalization",
          "sourceLang": "EN-us",
          "targetLangs": ["ko-kr", "JA-jp"]
        }
        """;

    ResponseEntity<TranslationMemorySummary> response =
        restTemplate.postForEntity(
            "/api/translation-memories",
            new HttpEntity<>(json, jsonHeaders()),
            TranslationMemorySummary.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    TranslationMemorySummary summary = Objects.requireNonNull(response.getBody());
    assertThat(summary.sourceLang()).isEqualTo("en-US");
    assertThat(summary.targetLangs()).containsExactlyInAnyOrder("ko-KR", "ja-JP");

    ResponseEntity<TranslationMemorySummary> fetched =
        restTemplate.exchange(
            "/api/translation-memories/{id}",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders()),
            TranslationMemorySummary.class,
            summary.id());
    assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
    TranslationMemorySummary fetchedBody = Objects.requireNonNull(fetched.getBody());
    assertThat(fetchedBody.sourceLang()).isEqualTo("en-US");
    assertThat(fetchedBody.targetLangs()).containsExactlyInAnyOrder("ko-KR", "ja-JP");
  }

  @Test
  @DisplayName("POST /translation-memories should reject duplicate canonical target languages")
  void shouldRejectDuplicateCanonicalTargetLanguages() {
    String json =
        """
        {
          "name": "TM duplicate targets",
          "sourceLang": "en-US",
          "targetLangs": ["ko-KR", "ko-kr"]
        }
        """;

    ResponseEntity<ErrorResponse> response =
        restTemplate.postForEntity(
            "/api/translation-memories",
            new HttpEntity<>(json, jsonHeaders()),
            ErrorResponse.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("VALIDATION_ERROR");
    assertThat(body.fieldErrors()).containsKey("targetLangs");
  }

  @Test
  @DisplayName("GET /translation-memories should honor non-aligned offsets")
  @SuppressWarnings("unchecked")
  void shouldHonorNonAlignedOffsetWindow() {
    tmRepository.deleteAll();
    String prefix = "tm-offset-" + java.util.UUID.randomUUID();
    createTranslationMemory(prefix + "-A");
    createTranslationMemory(prefix + "-B");
    createTranslationMemory(prefix + "-C");

    ResponseEntity<Map<String, Object>> response =
        restTemplate.exchange(
            "/api/translation-memories?search=" + prefix + "&offset=1&limit=2&sort=NAME&dir=ASC",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders()),
            new ParameterizedTypeReference<>() {});

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    Map<String, Object> body = Objects.requireNonNull(response.getBody());
    assertThat(body.get("offset")).isEqualTo(1);
    assertThat(body.get("limit")).isEqualTo(2);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items =
        (List<Map<String, Object>>) Objects.requireNonNull(body.get("items"));
    assertThat(items).hasSize(2);
    assertThat(items.get(0).get("name")).isEqualTo(prefix + "-B");
    assertThat(items.get(1).get("name")).isEqualTo(prefix + "-C");
  }

  private void createTranslationMemory(String name) {
    String json =
        """
        {
          "name": "%s",
          "sourceLang": "en-US",
          "targetLangs": ["ko-KR", "ja-JP"]
        }
        """
            .formatted(name);
    ResponseEntity<TranslationMemorySummary> response =
        restTemplate.postForEntity(
            "/api/translation-memories",
            new HttpEntity<>(json, jsonHeaders()),
            TranslationMemorySummary.class);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
  }

  private HttpHeaders authHeaders() {
    return SecurityTestUtils.createAuthHeaders();
  }

  private HttpHeaders jsonHeaders() {
    HttpHeaders headers = authHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    return headers;
  }
}
