package com.catnib.poc.tm.api.rest.tu;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.authz.ResourceRole;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.authz.RoleBindingMutation;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import com.catnib.poc.platform.web.ErrorResponse;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitVariant;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.dto.tu.TranslationUnitVariantSummary;
import com.catnib.poc.tm.usecase.authz.TmRoleBindingStore;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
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
import org.springframework.core.env.Environment;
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

@BaseSpringBootNoKafkaTest(webEnvironment = WebEnvironment.RANDOM_PORT)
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
  @Autowired TmRoleBindingStore roleBindingStore;
  @Autowired Environment environment;

  private TranslationMemory testTm;

  @BeforeEach
  void setUp() {
    tuRepository.deleteAll();
    tmRepository.deleteAll();

    testTm = new TranslationMemory("Test TM", "en-US", Set.of("ko-KR", "ja-JP"));
    testTm = tmRepository.save(testTm);
  }

  @Test
  @DisplayName("Runtime disables Open Session In View")
  void runtimeDisablesOpenInView() {
    assertThat(environment.getProperty("spring.jpa.open-in-view", Boolean.class)).isFalse();
  }

  @Test
  @DisplayName("POST /translation-units should create multiple TUs")
  void shouldCreateMultipleTUs() {
    String json =
        """
        {
          "units": [
            {
              "stringId": "tm_hello",
              "sourceLang": "en-US",
              "sourceSeg": "Hello",
              "variants": [{"targetLang": "ko-KR", "targetSeg": "안녕"}]
            },
            {
              "stringId": "tm_goodbye",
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
              "stringId": "tm_invalid_source",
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
          "stringId": "tm_hello_single",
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
    assertThat(Objects.requireNonNull(response.getBody()).stringId()).isEqualTo("tm_hello_single");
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
  @DisplayName("GET /translation-units should return 400 INVALID_REGEX for invalid regex")
  void shouldReturnInvalidRegexForListEndpoint() {
    URI uri =
        org.springframework.web.util.UriComponentsBuilder.fromUriString(
                Objects.requireNonNull(restTemplate.getRootUri()))
            .path("/api/translation-memories/{tmId}/translation-units")
            .queryParam("search", "[")
            .queryParam("searchMode", "REGEX")
            .buildAndExpand(testTm.getId())
            .encode()
            .toUri();
    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            uri,
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(OWNER_READ_TOKEN)),
            ErrorResponse.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(Objects.requireNonNull(response.getBody()).code()).isEqualTo("INVALID_REGEX");
  }

  @Test
  @DisplayName(
      "GET /translation-units/search-matches should return 400 INVALID_REGEX for invalid regex")
  void shouldReturnInvalidRegexForSearchMatchesEndpoint() {
    URI uri =
        org.springframework.web.util.UriComponentsBuilder.fromUriString(
                Objects.requireNonNull(restTemplate.getRootUri()))
            .path("/api/translation-memories/{tmId}/translation-units/search-matches")
            .queryParam("search", "[")
            .queryParam("searchMode", "REGEX")
            .buildAndExpand(testTm.getId())
            .encode()
            .toUri();
    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            uri,
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(OWNER_READ_TOKEN)),
            ErrorResponse.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(Objects.requireNonNull(response.getBody()).code()).isEqualTo("INVALID_REGEX");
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
  @DisplayName("POST /translation-units should deny non-owner write scope without TM binding")
  void shouldDenyCreateForNonOwnerWithoutBinding() {
    String json =
        """
        {
          "units": [
            {
              "stringId": "tm_denied_create",
              "sourceLang": "en-US",
              "sourceSeg": "Denied create",
              "variants": [{"targetLang": "ko-KR", "targetSeg": "거부"}]
            }
          ]
        }
        """;

    ResponseEntity<ErrorResponse> response =
        restTemplate.postForEntity(
            "/api/translation-memories/{tmId}/translation-units",
            new HttpEntity<>(json, jsonHeaders(NON_OWNER_WRITE_TOKEN)),
            ErrorResponse.class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(Objects.requireNonNull(response.getBody()).code()).isEqualTo("AUTH_FORBIDDEN");
  }

  @Test
  @DisplayName("POST /translation-units should allow non-owner editor binding")
  void shouldAllowCreateForNonOwnerWithEditorBinding() {
    grantTranslationMemoryRole(testTm.getId(), NON_OWNER_USER_ID, ResourceRole.EDITOR);
    String json =
        """
        {
          "units": [
            {
              "stringId": "tm_bound_create",
              "sourceLang": "en-US",
              "sourceSeg": "Bound create",
              "variants": [{"targetLang": "ko-KR", "targetSeg": "허용"}]
            }
          ]
        }
        """;

    ResponseEntity<TranslationUnitSummary[]> response =
        restTemplate.postForEntity(
            "/api/translation-memories/{tmId}/translation-units",
            new HttpEntity<>(json, jsonHeaders(NON_OWNER_WRITE_TOKEN)),
            TranslationUnitSummary[].class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    assertThat(response.getBody()).hasSize(1);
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
  @DisplayName("GET /translation-units should return 403 for non-owner without binding")
  void shouldReturn403ForListWithoutBinding() {
    tuRepository.save(
        new TranslationUnit(
            testTm, "en-US", "Hidden", Set.of(new TranslationUnitVariant("ko-KR", "숨김"))));

    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units?search=Hidden",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(NON_OWNER_READ_TOKEN)),
            ErrorResponse.class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(Objects.requireNonNull(response.getBody()).code()).isEqualTo("AUTH_FORBIDDEN");
  }

  @Test
  @DisplayName("GET /translation-units should allow non-owner viewer binding")
  void shouldAllowListWithViewerBinding() {
    grantTranslationMemoryRole(testTm.getId(), NON_OWNER_USER_ID, ResourceRole.VIEWER);
    tuRepository.save(
        new TranslationUnit(
            testTm, "en-US", "Visible", Set.of(new TranslationUnitVariant("ko-KR", "보임"))));

    ResponseEntity<String> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units?search=Visible",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(NON_OWNER_READ_TOKEN)),
            String.class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(Objects.requireNonNull(response.getBody())).contains("\"sourceSeg\":\"Visible\"");
  }

  @Test
  @DisplayName(
      "GET /translation-units/search-matches should return 403 for non-owner without binding")
  void shouldReturn403ForSearchMatchesWithoutBinding() {
    tuRepository.save(
        new TranslationUnit(
            testTm, "en-US", "Match hidden", Set.of(new TranslationUnitVariant("ko-KR", "검색숨김"))));

    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units/search-matches?search=hidden",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(NON_OWNER_READ_TOKEN)),
            ErrorResponse.class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(Objects.requireNonNull(response.getBody()).code()).isEqualTo("AUTH_FORBIDDEN");
  }

  @Test
  @DisplayName("GET /translation-units/search-matches should allow non-owner viewer binding")
  void shouldAllowSearchMatchesWithViewerBinding() {
    grantTranslationMemoryRole(testTm.getId(), NON_OWNER_USER_ID, ResourceRole.VIEWER);
    tuRepository.save(
        new TranslationUnit(
            testTm, "en-US", "Match visible", Set.of(new TranslationUnitVariant("ko-KR", "검색보임"))));

    ResponseEntity<String> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units/search-matches?search=visible",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(NON_OWNER_READ_TOKEN)),
            String.class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(Objects.requireNonNull(response.getBody())).contains("\"total\":1");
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
              "stringId": "tm_missing_tm",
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

    ResponseEntity<ErrorResponse> listResponse =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units?search=hello",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(OWNER_READ_TOKEN)),
            ErrorResponse.class,
            fakeTmId);
    assertThat(listResponse.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(Objects.requireNonNull(listResponse.getBody()).code()).isEqualTo("NOT_FOUND");

    ResponseEntity<ErrorResponse> matchResponse =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units/search-matches?search=hello",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(OWNER_READ_TOKEN)),
            ErrorResponse.class,
            fakeTmId);
    assertThat(matchResponse.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(Objects.requireNonNull(matchResponse.getBody()).code()).isEqualTo("NOT_FOUND");
  }

  @Test
  @DisplayName(
      "POST /translation-units/single should canonicalize persisted source and target tags")
  void shouldCanonicalizePersistedLanguagesOnCreate() {
    String json =
        """
        {
          "stringId": "tm_canonical_source",
          "sourceLang": "EN-us",
          "sourceSeg": "Canonical source",
          "variants": [
            {"targetLang": "ko-kr", "targetSeg": "정규화"},
            {"targetLang": "JA-jp", "targetSeg": "順序"}
          ]
        }
        """;

    ResponseEntity<TranslationUnitSummary> response =
        restTemplate.postForEntity(
            "/api/translation-memories/{tmId}/translation-units/single",
            new HttpEntity<>(json, jsonHeaders(OWNER_WRITE_TOKEN)),
            TranslationUnitSummary.class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    TranslationUnitSummary summary = Objects.requireNonNull(response.getBody());
    assertThat(summary.stringId()).isEqualTo("tm_canonical_source");
    assertThat(summary.sourceLang()).isEqualTo("en-US");
    assertThat(summary.variants())
        .extracting(TranslationUnitVariantSummary::targetLang)
        .containsExactly("ja-JP", "ko-KR");

    TranslationUnit persisted =
        tuRepository
            .findById(summary.id())
            .orElseThrow(() -> new AssertionError("Expected persisted translation unit"));
    assertThat(persisted.getSourceLang()).isEqualTo("en-US");
    assertThat(
            tuRepository
                .listByTm(
                    testTm.getId(),
                    new com.catnib.poc.tm.domain.tu.query.TranslationUnitListCriteria(
                        0,
                        10,
                        com.catnib.poc.tm.domain.tu.query.TranslationUnitSortField.CREATED_AT,
                        com.catnib.poc.platform.pagination.SortDirection.DESC,
                        "Canonical source",
                        com.catnib.poc.platform.search.SearchMode.SUBSTRING_IC,
                        List.of(ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE)))
                .items()
                .getFirst()
                .variants())
        .extracting(TranslationUnitVariant::getTargetLang)
        .containsExactly("ja-JP", "ko-KR");
  }

  @Test
  @DisplayName("PATCH /translation-units/{id} should canonicalize updated variant languages")
  void shouldCanonicalizePersistedLanguagesOnUpdate() {
    TranslationUnit existingTu =
        tuRepository.save(
            new TranslationUnit(
                testTm, "en-US", "Original", Set.of(new TranslationUnitVariant("ko-KR", "원래"))));

    String json =
        """
        {
          "variants": [
            {"targetLang": "ko-kr", "targetSeg": "수정"},
            {"targetLang": "JA-jp", "targetSeg": "更新"}
          ]
        }
        """;

    ResponseEntity<TranslationUnitSummary> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units/{tuId}",
            HttpMethod.PATCH,
            new HttpEntity<>(json, jsonHeaders(OWNER_WRITE_TOKEN)),
            TranslationUnitSummary.class,
            testTm.getId(),
            existingTu.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    TranslationUnitSummary summary = Objects.requireNonNull(response.getBody());
    assertThat(summary.variants())
        .extracting(TranslationUnitVariantSummary::targetLang)
        .containsExactly("ja-JP", "ko-KR");

    assertThat(
            tuRepository
                .listByTm(
                    testTm.getId(),
                    new com.catnib.poc.tm.domain.tu.query.TranslationUnitListCriteria(
                        0,
                        10,
                        com.catnib.poc.tm.domain.tu.query.TranslationUnitSortField.CREATED_AT,
                        com.catnib.poc.platform.pagination.SortDirection.DESC,
                        "Original",
                        com.catnib.poc.platform.search.SearchMode.SUBSTRING_IC,
                        List.of(ListTranslationUnitsQuery.SEARCH_TARGET_SOURCE)))
                .items()
                .getFirst()
                .variants())
        .extracting(TranslationUnitVariant::getTargetLang)
        .containsExactly("ja-JP", "ko-KR");
  }

  @Test
  @DisplayName("POST /translation-units/single should reject duplicate canonical variant languages")
  void shouldRejectDuplicateCanonicalVariantLanguagesOnCreate() {
    String json =
        """
        {
          "stringId": "tm_duplicate_canonical",
          "sourceLang": "en-US",
          "sourceSeg": "Duplicate canonical",
          "variants": [
            {"targetLang": "ko-KR", "targetSeg": "하나"},
            {"targetLang": "ko-kr", "targetSeg": "둘"}
          ]
        }
        """;

    ResponseEntity<ErrorResponse> response =
        restTemplate.postForEntity(
            "/api/translation-memories/{tmId}/translation-units/single",
            new HttpEntity<>(json, jsonHeaders(OWNER_WRITE_TOKEN)),
            ErrorResponse.class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("VALIDATION_ERROR");
    assertThat(body.fieldErrors()).containsKey("variants");
  }

  @Test
  @DisplayName("PATCH /translation-units/{id} should reject duplicate canonical variant languages")
  void shouldRejectDuplicateCanonicalVariantLanguagesOnUpdate() {
    TranslationUnit existingTu =
        tuRepository.save(
            new TranslationUnit(
                testTm, "en-US", "Original", Set.of(new TranslationUnitVariant("ko-KR", "원래"))));

    String json =
        """
        {
          "variants": [
            {"targetLang": "ja-JP", "targetSeg": "一"},
            {"targetLang": "JA-jp", "targetSeg": "二"}
          ]
        }
        """;

    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units/{tuId}",
            HttpMethod.PATCH,
            new HttpEntity<>(json, jsonHeaders(OWNER_WRITE_TOKEN)),
            ErrorResponse.class,
            testTm.getId(),
            existingTu.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("VALIDATION_ERROR");
    assertThat(body.fieldErrors()).containsKey("variants");
  }

  @Test
  @DisplayName("GET /translation-units should reject negative offset")
  void shouldRejectNegativeOffsetOnList() {
    grantTranslationMemoryRole(testTm.getId(), NON_OWNER_USER_ID, ResourceRole.VIEWER);

    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units?offset=-1",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(NON_OWNER_READ_TOKEN)),
            ErrorResponse.class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("VALIDATION_ERROR");
    assertThat(body.fieldErrors()).containsKey("offset");
  }

  @Test
  @DisplayName("GET /translation-units should reject out-of-range limit")
  void shouldRejectOutOfRangeLimitOnList() {
    grantTranslationMemoryRole(testTm.getId(), NON_OWNER_USER_ID, ResourceRole.VIEWER);

    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units?limit=201",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(NON_OWNER_READ_TOKEN)),
            ErrorResponse.class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("VALIDATION_ERROR");
    assertThat(body.fieldErrors()).containsKey("limit");
  }

  @Test
  @DisplayName("GET /translation-units should reject invalid search target tokens")
  void shouldRejectInvalidSearchTargetsOnList() {
    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units?search=hello&searchTargets=bad-target!",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(OWNER_READ_TOKEN)),
            ErrorResponse.class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("VALIDATION_ERROR");
    assertThat(Objects.requireNonNull(body.fieldErrors()).keySet())
        .anyMatch(key -> key.contains("searchTargets"));
  }

  @Test
  @DisplayName("GET /translation-units/search-matches should reject invalid filter target tokens")
  void shouldRejectInvalidSearchTargetsOnSearchMatches() {
    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units/search-matches?search=hello&filterSearch=hello&filterSearchTargets=bad-target!",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(OWNER_READ_TOKEN)),
            ErrorResponse.class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("VALIDATION_ERROR");
    assertThat(Objects.requireNonNull(body.fieldErrors()).keySet())
        .anyMatch(key -> key.contains("filterSearchTargets"));
  }

  @Test
  @DisplayName("GET /translation-units should reject oversized searchTargets lists")
  void shouldRejectOversizedSearchTargetsOnList() {
    String oversizedTargets =
        IntStream.range(0, 17).mapToObj(i -> "searchTargets=es").collect(Collectors.joining("&"));

    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units?search=hello&" + oversizedTargets,
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(OWNER_READ_TOKEN)),
            ErrorResponse.class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("VALIDATION_ERROR");
    assertThat(Objects.requireNonNull(body.fieldErrors()).keySet())
        .anyMatch(key -> key.contains("searchTargets"));
  }

  @Test
  @DisplayName("GET /translation-units/search-matches should reject oversized search target lists")
  void shouldRejectOversizedSearchTargetsOnSearchMatches() {
    String oversizedTargets =
        IntStream.range(0, 17).mapToObj(i -> "searchTargets=es").collect(Collectors.joining("&"));

    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units/search-matches?search=hello&"
                + oversizedTargets,
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(OWNER_READ_TOKEN)),
            ErrorResponse.class,
            testTm.getId());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("VALIDATION_ERROR");
    assertThat(Objects.requireNonNull(body.fieldErrors()).keySet())
        .anyMatch(key -> key.contains("searchTargets"));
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

  private void grantTranslationMemoryRole(UUID tmId, String userId, ResourceRole role) {
    roleBindingStore.upsert(
        new RoleBindingMutation(
            UUID.fromString(TENANT_ID),
            ResourceType.TRANSLATION_MEMORY,
            tmId,
            UUID.fromString(userId),
            role));
  }
}
