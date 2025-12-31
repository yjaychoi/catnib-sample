package com.catnib.poc.tm.api.rest.tu;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.web.ErrorResponse;
import com.catnib.poc.common.UserIds;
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
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Integration tests for TranslationUnit REST API controllers.
 *
 * <p>Tests bulk and single-entity CRUD operations including language code validation.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Testcontainers
@AutoConfigureTestRestTemplate
@ActiveProfiles(ProfileNames.SAAS)
@DisplayName("TranslationUnit Controllers - PostgreSQL")
class TranslationUnitControllerIntegrationTest {

  @Container
  static PostgreSQLContainer<?> postgres =
      new PostgreSQLContainer<>("postgres:16-alpine")
          .withDatabaseName("catnib_test")
          .withUsername("test")
          .withPassword("test");

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", postgres::getJdbcUrl);
    registry.add("spring.datasource.username", postgres::getUsername);
    registry.add("spring.datasource.password", postgres::getPassword);
    registry.add("spring.flyway.schemas", () -> "catnib_tm");
    registry.add("spring.flyway.create-schemas", () -> true);
    // Set search_path for native SQL queries (hikari.schema doesn't work reliably for PG)
    registry.add(
        "spring.datasource.hikari.connection-init-sql",
        () -> "SET search_path TO catnib_tm, public");
    // Use random gRPC port to avoid binding conflicts with other tests
    registry.add("grpc.port", () -> 0);
  }

  @Autowired TestRestTemplate restTemplate;
  @Autowired TranslationUnitRepository tuRepository;
  @Autowired TranslationMemoryRepository tmRepository;

  private TranslationMemory testTm;

  @BeforeEach
  void setUp() {
    tuRepository.deleteAll();
    tmRepository.deleteAll();

    testTm = new TranslationMemory("Test TM", "en-US", Set.of("ko-KR", "ja-JP"), UserIds.SYSTEM);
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

    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    HttpEntity<String> request = new HttpEntity<>(json, headers);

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

    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    HttpEntity<String> request = new HttpEntity<>(json, headers);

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

    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    HttpEntity<String> request = new HttpEntity<>(json, headers);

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
            testTm,
            "en-US",
            "Original",
            Set.of(new TranslationUnitVariant("ko-KR", "원래")),
            UserIds.SYSTEM);
    tuRepository.save(existingTu);

    String json =
        """
        {"sourceSeg": "Updated"}
        """;

    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    HttpEntity<String> request = new HttpEntity<>(json, headers);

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
                testTm, "en-US", "ToDelete", Set.of(new TranslationUnitVariant("ko-KR", "삭제")), UserIds.SYSTEM));

    restTemplate.delete(
        "/api/translation-memories/{tmId}/translation-units/{tuId}", testTm.getId(), tu.getId());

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

    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    HttpEntity<String> request = new HttpEntity<>(json, headers);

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
