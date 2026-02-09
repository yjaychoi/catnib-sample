package com.catnib.poc.tm.api.rest.tu;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.test.BaseSpringBootTest;
import com.catnib.poc.common.web.ErrorResponse;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitVariant;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.annotation.DirtiesContext;

@BaseSpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@DisplayName("TranslationUnit Controllers - PostgreSQL")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class TranslationUnitControllerIntegrationTest extends com.catnib.poc.tm.AbstractTmPostgresTest {

  static final String TENANT_ID = "00000000-0000-0000-0000-000000000002";
  static final String OWNER_USER_ID = "00000000-0000-0000-0000-000000000002";
  static final String NON_OWNER_USER_ID = "00000000-0000-0000-0000-000000000003";

  static final String OWNER_READ_TOKEN = "owner-read-token";
  static final String OWNER_WRITE_TOKEN = "owner-write-token";
  static final String NON_OWNER_READ_TOKEN = "non-owner-read-token";
  static final String NON_OWNER_WRITE_TOKEN = "non-owner-write-token";
  static final String NON_OWNER_ADMIN_TOKEN = "non-owner-admin-token";

  @TestConfiguration
  static class JwtDecoderOverrideConfig {
    @Bean
    @Primary
    JwtDecoder testJwtDecoder() {
      return token ->
          switch (token) {
            case OWNER_READ_TOKEN -> jwt(token, OWNER_USER_ID, "read");
            case OWNER_WRITE_TOKEN -> jwt(token, OWNER_USER_ID, "read write");
            case NON_OWNER_READ_TOKEN -> jwt(token, NON_OWNER_USER_ID, "read");
            case NON_OWNER_WRITE_TOKEN -> jwt(token, NON_OWNER_USER_ID, "read write");
            case NON_OWNER_ADMIN_TOKEN -> jwt(token, NON_OWNER_USER_ID, "read admin");
            default -> throw new BadJwtException("Unknown test token: " + token);
          };
    }

    private Jwt jwt(String token, String userId, String scope) {
      return Jwt.withTokenValue(token)
          .header("alg", "none")
          .claim("sub", userId)
          .claim("user_id", userId)
          .claim("tenant_id", TENANT_ID)
          .claim("scope", scope)
          .issuedAt(Instant.now())
          .expiresAt(Instant.now().plusSeconds(3600))
          .build();
    }
  }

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

    HttpEntity<String> request = new HttpEntity<>(json, jsonHeaders(OWNER_WRITE_TOKEN));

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

    HttpEntity<String> request = new HttpEntity<>(json, jsonHeaders(OWNER_WRITE_TOKEN));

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

    HttpEntity<String> request = new HttpEntity<>(json, jsonHeaders(OWNER_WRITE_TOKEN));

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
    TranslationUnit existingTu =
        tuRepository.save(
            new TranslationUnit(
                testTm, "en-US", "Origin", Set.of(new TranslationUnitVariant("ko-KR", "원래"))));

    String json =
        """
        {"sourceSeg": "Updated"}
        """;

    HttpEntity<String> request = new HttpEntity<>(json, jsonHeaders(OWNER_WRITE_TOKEN));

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

    restTemplate.exchange(
        "/api/translation-memories/{tmId}/translation-units/{tuId}",
        HttpMethod.DELETE,
        new HttpEntity<>(authHeaders(OWNER_WRITE_TOKEN)),
        Void.class,
        testTm.getId(),
        tu.getId());

    assertThat(tuRepository.findById(tu.getId())).isEmpty();
  }

  @Test
  @DisplayName("PATCH /translation-units should return 404 when TU belongs to a different TM")
  void shouldReturn404ForBulkUpdateWithCrossTmIds() {
    TranslationMemory otherTm =
        tmRepository.save(new TranslationMemory("Other TM", "en-US", Set.of("ko-KR")));
    TranslationUnit otherTmUnit =
        tuRepository.save(
            new TranslationUnit(
                otherTm, "en-US", "Other", Set.of(new TranslationUnitVariant("ko-KR", "다른"))));

    String json =
        """
        {
          "units": [
            {
              "id": "%s",
              "sourceSeg": "Updated"
            }
          ]
        }
        """
            .formatted(otherTmUnit.getId());

    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units",
            HttpMethod.PATCH,
            new HttpEntity<>(json, jsonHeaders(OWNER_WRITE_TOKEN)),
            ErrorResponse.class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(Objects.requireNonNull(response.getBody()).code()).isEqualTo("NOT_FOUND");
  }

  @Test
  @DisplayName("DELETE /translation-units should return 404 when any ID is missing")
  void shouldReturn404ForBulkDeleteWithMissingIds() {
    TranslationUnit existing =
        tuRepository.save(
            new TranslationUnit(
                testTm, "en-US", "Existing", Set.of(new TranslationUnitVariant("ko-KR", "존재"))));

    UUID missingId = UUID.randomUUID();
    String json = "{\"ids\":[\"" + existing.getId() + "\",\"" + missingId + "\"]}";

    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units",
            HttpMethod.DELETE,
            new HttpEntity<>(json, jsonHeaders(OWNER_WRITE_TOKEN)),
            ErrorResponse.class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(Objects.requireNonNull(response.getBody()).code()).isEqualTo("NOT_FOUND");
  }

  @Test
  @DisplayName("PATCH /translation-units/{id} should return 404 for TU outside path TM")
  void shouldReturn404ForSingleUpdateOutsidePathTm() {
    TranslationMemory otherTm =
        tmRepository.save(new TranslationMemory("Other TM", "en-US", Set.of("ko-KR")));
    TranslationUnit outOfScope =
        tuRepository.save(
            new TranslationUnit(
                otherTm, "en-US", "Outside", Set.of(new TranslationUnitVariant("ko-KR", "범위밖"))));

    String json =
        """
        {"sourceSeg": "Nope"}
        """;

    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units/{tuId}",
            HttpMethod.PATCH,
            new HttpEntity<>(json, jsonHeaders(OWNER_WRITE_TOKEN)),
            ErrorResponse.class,
            testTm.getId(),
            outOfScope.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(Objects.requireNonNull(response.getBody()).code()).isEqualTo("NOT_FOUND");
  }

  @Test
  @DisplayName("DELETE /translation-units/{id} should return 404 for TU outside path TM")
  void shouldReturn404ForSingleDeleteOutsidePathTm() {
    TranslationMemory otherTm =
        tmRepository.save(new TranslationMemory("Other TM", "en-US", Set.of("ko-KR")));
    TranslationUnit outOfScope =
        tuRepository.save(
            new TranslationUnit(
                otherTm, "en-US", "Outside", Set.of(new TranslationUnitVariant("ko-KR", "범위밖"))));

    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units/{tuId}",
            HttpMethod.DELETE,
            new HttpEntity<>(authHeaders(OWNER_WRITE_TOKEN)),
            ErrorResponse.class,
            testTm.getId(),
            outOfScope.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(Objects.requireNonNull(response.getBody()).code()).isEqualTo("NOT_FOUND");
  }

  @Test
  @DisplayName("PATCH /translation-units/{id} should return 403 for non-owner read-only user")
  void shouldReturn403ForNonOwnerReadOnlyUser() {
    TranslationUnit existingTu =
        tuRepository.save(
            new TranslationUnit(
                testTm, "en-US", "Origin", Set.of(new TranslationUnitVariant("ko-KR", "원래"))));

    String json =
        """
        {"sourceSeg": "Denied"}
        """;

    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units/{tuId}",
            HttpMethod.PATCH,
            new HttpEntity<>(json, jsonHeaders(NON_OWNER_READ_TOKEN)),
            ErrorResponse.class,
            testTm.getId(),
            existingTu.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(Objects.requireNonNull(response.getBody()).code()).isEqualTo("AUTH_FORBIDDEN");
  }

  @Test
  @DisplayName("PATCH /translation-units/{id} should deny non-owner with write scope only")
  void shouldDenyNonOwnerWithWriteScopeOnly() {
    TranslationUnit existingTu =
        tuRepository.save(
            new TranslationUnit(
                testTm, "en-US", "Origin", Set.of(new TranslationUnitVariant("ko-KR", "원래"))));

    String json =
        """
        {"sourceSeg": "Allowed by write scope"}
        """;

    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units/{tuId}",
            HttpMethod.PATCH,
            new HttpEntity<>(json, jsonHeaders(NON_OWNER_WRITE_TOKEN)),
            ErrorResponse.class,
            testTm.getId(),
            existingTu.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(Objects.requireNonNull(response.getBody()).code()).isEqualTo("AUTH_FORBIDDEN");
  }

  @Test
  @DisplayName("DELETE /translation-units/{id} should allow non-owner with admin scope")
  void shouldAllowNonOwnerWithAdminScope() {
    TranslationUnit tu =
        tuRepository.save(
            new TranslationUnit(
                testTm, "en-US", "ToDelete", Set.of(new TranslationUnitVariant("ko-KR", "삭제"))));

    ResponseEntity<Void> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units/{tuId}",
            HttpMethod.DELETE,
            new HttpEntity<>(authHeaders(NON_OWNER_ADMIN_TOKEN)),
            Void.class,
            testTm.getId(),
            tu.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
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

    ResponseEntity<ErrorResponse> response =
        restTemplate.postForEntity(
            "/api/translation-memories/{tmId}/translation-units",
            new HttpEntity<>(json, jsonHeaders(OWNER_WRITE_TOKEN)),
            ErrorResponse.class,
            fakeTmId);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(Objects.requireNonNull(response.getBody()).code()).isEqualTo("NOT_FOUND");
  }

  private HttpHeaders jsonHeaders(String token) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    headers.setBearerAuth(token);
    return headers;
  }

  private HttpHeaders authHeaders(String token) {
    HttpHeaders headers = new HttpHeaders();
    headers.setBearerAuth(token);
    return headers;
  }
}
