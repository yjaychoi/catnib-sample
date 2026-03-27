package com.catnib.poc.tm.api.rest.tm;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.authz.ResourceRole;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.authz.RoleBindingMutation;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import com.catnib.poc.platform.web.ErrorResponse;
import com.catnib.poc.tm.AbstractTmPostgresTest;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import com.catnib.poc.tm.usecase.authz.TmRoleBindingStore;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
import org.springframework.core.ParameterizedTypeReference;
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
import org.springframework.web.util.UriComponentsBuilder;

@BaseSpringBootNoKafkaTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@DisplayName("TranslationMemory Controllers - PostgreSQL")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class TranslationMemoryControllerIntegrationTest extends AbstractTmPostgresTest {

  static final String TENANT_ID = "00000000-0000-0000-0000-000000000002";
  static final String OWNER_USER_ID = "00000000-0000-0000-0000-000000000002";
  static final String NON_OWNER_USER_ID = "00000000-0000-0000-0000-000000000003";

  static final String OWNER_READ_TOKEN = "owner-read-token";
  static final String OWNER_WRITE_TOKEN = "owner-write-token";
  static final String NON_OWNER_READ_TOKEN = "non-owner-read-token";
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
  @Autowired TranslationMemoryRepository tmRepository;
  @Autowired TmRoleBindingStore roleBindingStore;
  @Autowired Environment environment;

  @BeforeEach
  void setUp() {
    tmRepository.deleteAll();
  }

  @Test
  @DisplayName("Runtime disables Open Session In View")
  void runtimeDisablesOpenInView() {
    assertThat(environment.getProperty("spring.jpa.open-in-view", Boolean.class)).isFalse();
  }

  @Test
  @DisplayName("POST /translation-memories should create a TM")
  void shouldCreateTranslationMemory() {
    String json =
        """
        {
          "name": "TM create integration",
          "sourceLang": "en-US",
          "targetLangs": ["ko-KR", "ja-JP"]
        }
        """;

    HttpEntity<String> request = new HttpEntity<>(json, jsonHeaders(OWNER_WRITE_TOKEN));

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
  @DisplayName("GET /translation-memories/{id} should return 403 for non-owner without binding")
  void shouldReturn403ForGetWithoutBinding() {
    TranslationMemorySummary summary = createTranslationMemory("TM forbidden", OWNER_WRITE_TOKEN);

    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories/{id}",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(NON_OWNER_READ_TOKEN)),
            ErrorResponse.class,
            summary.id());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(Objects.requireNonNull(response.getBody()).code()).isEqualTo("AUTH_FORBIDDEN");
  }

  @Test
  @DisplayName("GET /translation-memories/{id} should allow non-owner viewer binding")
  void shouldAllowGetWithViewerBinding() {
    TranslationMemorySummary summary = createTranslationMemory("TM shared", OWNER_WRITE_TOKEN);
    grantTranslationMemoryRole(summary.id(), NON_OWNER_USER_ID, ResourceRole.VIEWER);

    ResponseEntity<TranslationMemorySummary> response =
        restTemplate.exchange(
            "/api/translation-memories/{id}",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(NON_OWNER_READ_TOKEN)),
            TranslationMemorySummary.class,
            summary.id());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(Objects.requireNonNull(response.getBody()).id()).isEqualTo(summary.id());
  }

  @Test
  @DisplayName("POST /translation-memories should canonicalize persisted language tags")
  void shouldCanonicalizePersistedLanguageTags() {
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
            new HttpEntity<>(json, jsonHeaders(OWNER_WRITE_TOKEN)),
            TranslationMemorySummary.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    TranslationMemorySummary summary = Objects.requireNonNull(response.getBody());
    assertThat(summary.sourceLang()).isEqualTo("en-US");
    assertThat(summary.targetLangs()).containsExactly("ja-JP", "ko-KR");

    ResponseEntity<TranslationMemorySummary> fetched =
        restTemplate.exchange(
            "/api/translation-memories/{id}",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(OWNER_READ_TOKEN)),
            TranslationMemorySummary.class,
            summary.id());
    assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
    TranslationMemorySummary fetchedBody = Objects.requireNonNull(fetched.getBody());
    assertThat(fetchedBody.sourceLang()).isEqualTo("en-US");
    assertThat(fetchedBody.targetLangs()).containsExactly("ja-JP", "ko-KR");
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
            new HttpEntity<>(json, jsonHeaders(OWNER_WRITE_TOKEN)),
            ErrorResponse.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("VALIDATION_ERROR");
    assertThat(body.fieldErrors()).containsKey("targetLangs");
  }

  @Test
  @DisplayName("GET /translation-memories should return only readable subset for non-owner")
  @SuppressWarnings("unchecked")
  void shouldFilterListToAuthorizedSubset() {
    String prefix = "tm-authz-" + UUID.randomUUID();
    TranslationMemorySummary hidden =
        createTranslationMemory(prefix + "-hidden", OWNER_WRITE_TOKEN);
    TranslationMemorySummary visible =
        createTranslationMemory(prefix + "-visible", OWNER_WRITE_TOKEN);
    grantTranslationMemoryRole(visible.id(), NON_OWNER_USER_ID, ResourceRole.VIEWER);

    ResponseEntity<Map<String, Object>> response =
        restTemplate.exchange(
            "/api/translation-memories?search=" + prefix + "&offset=0&limit=10&sort=NAME&dir=ASC",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(NON_OWNER_READ_TOKEN)),
            new ParameterizedTypeReference<>() {});

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    Map<String, Object> body = Objects.requireNonNull(response.getBody());
    assertThat(body.get("total")).isEqualTo(1);
    List<Map<String, Object>> items =
        (List<Map<String, Object>>) Objects.requireNonNull(body.get("items"));
    assertThat(items).hasSize(1);
    assertThat(items.getFirst().get("id")).isEqualTo(visible.id().toString());
    assertThat(items.getFirst().get("name")).isEqualTo(prefix + "-visible");
    assertThat(hidden.id()).isNotEqualTo(visible.id());
  }

  @Test
  @DisplayName("GET /translation-memories should allow admin bypass without role bindings")
  @SuppressWarnings("unchecked")
  void shouldAllowAdminBypassOnList() {
    String prefix = "tm-admin-" + UUID.randomUUID();
    createTranslationMemory(prefix + "-A", OWNER_WRITE_TOKEN);
    createTranslationMemory(prefix + "-B", OWNER_WRITE_TOKEN);

    ResponseEntity<Map<String, Object>> response =
        restTemplate.exchange(
            "/api/translation-memories?search=" + prefix + "&offset=0&limit=10&sort=NAME&dir=ASC",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(NON_OWNER_ADMIN_TOKEN)),
            new ParameterizedTypeReference<>() {});

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    Map<String, Object> body = Objects.requireNonNull(response.getBody());
    assertThat(body.get("total")).isEqualTo(2);
    List<Map<String, Object>> items =
        (List<Map<String, Object>>) Objects.requireNonNull(body.get("items"));
    assertThat(items).hasSize(2);
  }

  @Test
  @DisplayName("GET /translation-memories should honor non-aligned offsets")
  @SuppressWarnings("unchecked")
  void shouldHonorNonAlignedOffsetWindow() {
    String prefix = "tm-offset-" + UUID.randomUUID();
    createTranslationMemory(prefix + "-A", OWNER_WRITE_TOKEN);
    createTranslationMemory(prefix + "-B", OWNER_WRITE_TOKEN);
    createTranslationMemory(prefix + "-C", OWNER_WRITE_TOKEN);

    ResponseEntity<Map<String, Object>> response =
        restTemplate.exchange(
            "/api/translation-memories?search=" + prefix + "&offset=1&limit=2&sort=NAME&dir=ASC",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(OWNER_READ_TOKEN)),
            new ParameterizedTypeReference<>() {});

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    Map<String, Object> body = Objects.requireNonNull(response.getBody());
    assertThat(body.get("offset")).isEqualTo(1);
    assertThat(body.get("limit")).isEqualTo(2);
    List<Map<String, Object>> items =
        (List<Map<String, Object>>) Objects.requireNonNull(body.get("items"));
    assertThat(items).hasSize(2);
    assertThat(items.get(0).get("name")).isEqualTo(prefix + "-B");
    assertThat(items.get(1).get("name")).isEqualTo(prefix + "-C");
  }

  @Test
  @DisplayName("GET /translation-memories should reject negative offset")
  void shouldRejectNegativeOffset() {
    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories?offset=-1",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(OWNER_READ_TOKEN)),
            ErrorResponse.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("VALIDATION_ERROR");
    assertThat(body.fieldErrors()).containsKey("offset");
  }

  @Test
  @DisplayName("GET /translation-memories should reject out-of-range limit")
  void shouldRejectOutOfRangeLimit() {
    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories?limit=201",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(OWNER_READ_TOKEN)),
            ErrorResponse.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("VALIDATION_ERROR");
    assertThat(body.fieldErrors()).containsKey("limit");
  }

  @Test
  @DisplayName("GET /translation-memories should treat %, _, and backslash literally")
  @SuppressWarnings("unchecked")
  void shouldTreatWildcardCharactersLiterallyInTopLevelSearch() {
    String literal = "tm-literal-%_\\\\";
    createTranslationMemory(literal, OWNER_WRITE_TOKEN);
    createTranslationMemory("tm-literal-AXX", OWNER_WRITE_TOKEN);
    URI uri =
        UriComponentsBuilder.fromUriString(Objects.requireNonNull(restTemplate.getRootUri()))
            .path("/api/translation-memories")
            .queryParam("search", literal)
            .queryParam("offset", 0)
            .queryParam("limit", 10)
            .queryParam("sort", "NAME")
            .queryParam("dir", "ASC")
            .build()
            .encode()
            .toUri();

    ResponseEntity<Map<String, Object>> response =
        restTemplate.exchange(
            uri,
            HttpMethod.GET,
            new HttpEntity<>(authHeaders(OWNER_READ_TOKEN)),
            new ParameterizedTypeReference<>() {});

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    Map<String, Object> body = Objects.requireNonNull(response.getBody());
    assertThat(body.get("total")).isEqualTo(1);
    List<Map<String, Object>> items =
        (List<Map<String, Object>>) Objects.requireNonNull(body.get("items"));
    assertThat(items)
        .singleElement()
        .satisfies(
            item -> {
              assertThat(item.get("name")).isEqualTo(literal);
              assertThat(item.get("targetLangs")).isEqualTo(List.of("ja-JP", "ko-KR"));
            });
  }

  private TranslationMemorySummary createTranslationMemory(String name, String token) {
    String escapedName = name.replace("\\", "\\\\").replace("\"", "\\\"");
    String json =
        """
        {
          "name": "%s",
          "sourceLang": "en-US",
          "targetLangs": ["ko-KR", "ja-JP"]
        }
        """
            .formatted(escapedName);
    ResponseEntity<TranslationMemorySummary> response =
        restTemplate.postForEntity(
            "/api/translation-memories",
            new HttpEntity<>(json, jsonHeaders(token)),
            TranslationMemorySummary.class);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    return Objects.requireNonNull(response.getBody());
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

  private HttpHeaders authHeaders(String token) {
    HttpHeaders headers = new HttpHeaders();
    headers.setBearerAuth(token);
    return headers;
  }

  private HttpHeaders jsonHeaders(String token) {
    HttpHeaders headers = authHeaders(token);
    headers.setContentType(MediaType.APPLICATION_JSON);
    return headers;
  }
}
