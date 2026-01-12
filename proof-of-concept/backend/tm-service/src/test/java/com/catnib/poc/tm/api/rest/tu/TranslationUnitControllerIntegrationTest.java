package com.catnib.poc.tm.api.rest.tu;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.test.TestSecurityConfig;
import com.catnib.poc.common.test.WithDefaultSecurityContext;
import com.catnib.poc.common.web.ErrorResponse;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitVariant;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

/**
 * Integration tests for TranslationUnit REST API controllers.
 *
 * <p>Tests bulk and single-entity CRUD operations including language code validation.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@ActiveProfiles(ProfileNames.SAAS)
@Import(TestSecurityConfig.class)
@DisplayName("TranslationUnit Controllers - PostgreSQL")
@WithDefaultSecurityContext
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class TranslationUnitControllerIntegrationTest extends com.catnib.poc.tm.AbstractTmPostgresTest {

  @Autowired TestRestTemplate restTemplate;
  @Autowired TranslationUnitRepository tuRepository;
  @Autowired TranslationMemoryRepository tmRepository;

  private TranslationMemory testTm;

  @BeforeEach
  void setUp() {
    tuRepository.deleteAll();
    tmRepository.deleteAll();

    testTm = new TranslationMemory("Test TM", "en-US", Set.of("ko-KR", "ja-JP"));
    testTm = tmRepository.save(testTm);
  }

  @Test
  @DisplayName("POST /translation-units should create multiple TUs")
  void shouldCreateMultipleTUs() {
    String json =
        """
        {
          "units": [
            {
              "sourceLang": "en-US",
              "sourceSeg": "Hello",
              "variants": [{"targetLang": "ko-KR", "targetSeg": "안녕"}]
            },
            {
              "sourceLang": "en-US",
              "sourceSeg": "Goodbye",
              "variants": [{"targetLang": "ko-KR", "targetSeg": "안녕히"}]
            }
          ]
        }
        """;

    HttpEntity<String> request =
        new HttpEntity<>(json, com.catnib.poc.common.test.SecurityTestUtils.createAuthHeaders());

    ResponseEntity<TranslationUnitSummary[]> response =
        restTemplate.postForEntity(
            "/api/translation-memories/{tmId}/translation-units",
            request,
            TranslationUnitSummary[].class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    assertThat(response.getBody()).hasSize(2);
  }

  @Test
  @DisplayName("POST /translation-units should reject source language mismatch")
  void shouldRejectSourceLanguageMismatch() {
    String json =
        """
        {
          "units": [
            {
              "sourceLang": "ko-KR",
              "sourceSeg": "안녕",
              "variants": [{"targetLang": "en-US", "targetSeg": "Hello"}]
            }
          ]
        }
        """;

    HttpEntity<String> request =
        new HttpEntity<>(json, com.catnib.poc.common.test.SecurityTestUtils.createAuthHeaders());

    ResponseEntity<ErrorResponse> response =
        restTemplate.postForEntity(
            "/api/translation-memories/{tmId}/translation-units",
            request,
            ErrorResponse.class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(response.getBody()).isNotNull();
    assertThat(Objects.requireNonNull(response.getBody()).code())
        .isEqualTo("INVALID_LANGUAGE_CODE");
  }

  @Test
  @DisplayName("POST /translation-units/single should create single TU")
  void shouldCreateSingleTU() {
    String json =
        """
        {
          "sourceLang": "en-US",
          "sourceSeg": "Hello",
          "variants": [{"targetLang": "ko-KR", "targetSeg": "안녕"}]
        }
        """;

    HttpEntity<String> request =
        new HttpEntity<>(json, com.catnib.poc.common.test.SecurityTestUtils.createAuthHeaders());

    ResponseEntity<TranslationUnitSummary> response =
        restTemplate.postForEntity(
            "/api/translation-memories/{tmId}/translation-units/single",
            request,
            TranslationUnitSummary.class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    assertThat(response.getBody()).isNotNull();
    assertThat(Objects.requireNonNull(response.getBody()).sourceSeg()).isEqualTo("Hello");
  }

  @Test
  @DisplayName("PATCH /translation-units/{id} should update single TU")
  void shouldUpdateSingleTU() {
    var existingTu =
        new TranslationUnit(
            testTm, "en-US", "Origin", Set.of(new TranslationUnitVariant("ko-KR", "원래")));
    tuRepository.save(existingTu);

    String json =
        """
        {"sourceSeg": "Updated"}
        """;

    HttpEntity<String> request =
        new HttpEntity<>(json, com.catnib.poc.common.test.SecurityTestUtils.createAuthHeaders());

    ResponseEntity<TranslationUnitSummary> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units/{tuId}",
            HttpMethod.PATCH,
            request,
            TranslationUnitSummary.class,
            testTm.getId(),
            existingTu.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getBody()).isNotNull();
    assertThat(Objects.requireNonNull(response.getBody()).sourceSeg()).isEqualTo("Updated");
  }

  @Test
  @DisplayName("DELETE /translation-units/{id} should delete single TU")
  void shouldDeleteSingleTU() {
    TranslationUnit tu =
        tuRepository.save(
            new TranslationUnit(
                testTm, "en-US", "ToDelete", Set.of(new TranslationUnitVariant("ko-KR", "삭제"))));

    HttpEntity<Void> request =
        new HttpEntity<>(com.catnib.poc.common.test.SecurityTestUtils.createAuthHeaders());

    restTemplate.exchange(
        "/api/translation-memories/{tmId}/translation-units/{tuId}",
        HttpMethod.DELETE,
        request,
        Void.class,
        testTm.getId(),
        tu.getId());

    assertThat(tuRepository.findById(tu.getId())).isEmpty();
  }

  @Test
  @DisplayName("Operations on non-existent TM should return 404")
  void shouldReturn404ForMissingTm() {
    UUID fakeTmId = UUID.randomUUID();
    String json =
        """
        {
          "units": [
            {
              "sourceLang": "en-US",
              "sourceSeg": "Hello",
              "variants": [{"targetLang": "ko-KR", "targetSeg": "안녕"}]
            }
          ]
        }
        """;

    HttpEntity<String> request =
        new HttpEntity<>(json, com.catnib.poc.common.test.SecurityTestUtils.createAuthHeaders());

    ResponseEntity<ErrorResponse> response =
        restTemplate.postForEntity(
            "/api/translation-memories/{tmId}/translation-units",
            request,
            ErrorResponse.class,
            fakeTmId);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(response.getBody()).isNotNull();
    assertThat(Objects.requireNonNull(response.getBody()).code()).isEqualTo("NOT_FOUND");
  }
}
