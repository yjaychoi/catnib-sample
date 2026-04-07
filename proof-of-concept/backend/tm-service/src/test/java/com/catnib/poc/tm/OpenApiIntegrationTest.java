package com.catnib.poc.tm;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import com.catnib.poc.platform.test.OpenApiProbeTestConfiguration;
import com.catnib.poc.platform.test.OpenApiPublicContractAssertions;
import com.catnib.poc.platform.test.OpenApiRequestContextProbe;
import com.catnib.poc.tm.usecase.authz.CheckResourceAccess;
import com.catnib.poc.tm.usecase.tm.CreateTranslationMemory;
import com.catnib.poc.tm.usecase.tm.GetTranslationMemory;
import com.catnib.poc.tm.usecase.tm.ListTranslationMemories;
import com.catnib.poc.tm.usecase.tu.CreateTranslationUnits;
import com.catnib.poc.tm.usecase.tu.DeleteTranslationUnits;
import com.catnib.poc.tm.usecase.tu.ListTranslationUnits;
import com.catnib.poc.tm.usecase.tu.SearchMatchingTranslationUnitIndices;
import com.catnib.poc.tm.usecase.tu.UpdateTranslationUnits;
import java.time.Duration;
import java.util.Objects;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@BaseSpringBootNoKafkaTest(
    classes = TmServiceApplication.class,
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "catnib.grpc.server-port=0",
      "catnib.datasource.enabled=false",
      "catnib.jpa.enabled=false",
      "catnib.storage.enabled=false",
      "spring.main.lazy-initialization=true",
      "spring.autoconfigure.exclude="
          + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
          + "org.springframework.boot.orm.jpa.autoconfigure.HibernateJpaAutoConfiguration,"
          + "org.springframework.boot.data.jpa.autoconfigure.JpaRepositoriesAutoConfiguration,"
          + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration"
    })
@Import(OpenApiProbeTestConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class OpenApiIntegrationTest {

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private CreateTranslationMemory createTranslationMemory;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private GetTranslationMemory getTranslationMemory;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private ListTranslationMemories listTranslationMemories;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private ListTranslationUnits listTranslationUnits;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private SearchMatchingTranslationUnitIndices searchMatchingTranslationUnitIndices;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private CreateTranslationUnits createTranslationUnits;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private UpdateTranslationUnits updateTranslationUnits;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private DeleteTranslationUnits deleteTranslationUnits;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private CheckResourceAccess checkResourceAccess;

  @Autowired private ApplicationContext applicationContext;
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
        webTestClient, openApiRequestContextProbe, "/tm");
  }

  @Test
  void openApiDoesNotRequireDataSource() {
    OpenApiPublicContractAssertions.assertNoDataSources(applicationContext);
  }

  @Test
  void openApiUsesApiVariantSummaryAndValidatedListQueryBounds() throws Exception {
    String body =
        Objects.requireNonNull(
            webTestClient
                .get()
                .uri("/v3/api-docs")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody());

    JsonNode schemas =
        JsonMapper.builder().build().readTree(body).path("components").path("schemas");
    JsonNode translationUnitSummary = schemas.path("TranslationUnitSummary");
    JsonNode variants =
        translationUnitSummary.path("properties").path("variants").path("items").path("$ref");
    JsonNode stringId = translationUnitSummary.path("properties").path("stringId");

    assertThat(schemas.has("TranslationUnitVariantSummary")).isTrue();
    assertThat(schemas.has("TranslationUnitVariant")).isFalse();
    assertThat(variants.stringValue())
        .isEqualTo("#/components/schemas/TranslationUnitVariantSummary");
    assertThat(stringId.path("description").asText())
        .contains("Stable user-facing entry identifier");

    JsonNode root = JsonMapper.builder().build().readTree(body);

    JsonNode tmOffsetSchema = parameterSchema(root, "/api/translation-memories", "offset");
    JsonNode tmLimitSchema = parameterSchema(root, "/api/translation-memories", "limit");
    assertThat(tmOffsetSchema.path("minimum").intValue()).isEqualTo(0);
    assertThat(tmOffsetSchema.path("default").intValue()).isEqualTo(0);
    assertThat(tmLimitSchema.path("minimum").intValue()).isEqualTo(1);
    assertThat(tmLimitSchema.path("maximum").intValue()).isEqualTo(200);
    assertThat(tmLimitSchema.path("default").intValue()).isEqualTo(50);

    JsonNode tuOffsetSchema =
        parameterSchema(root, "/api/translation-memories/{tmId}/translation-units", "offset");
    JsonNode tuLimitSchema =
        parameterSchema(root, "/api/translation-memories/{tmId}/translation-units", "limit");
    assertThat(tuOffsetSchema.path("minimum").intValue()).isEqualTo(0);
    assertThat(tuOffsetSchema.path("default").intValue()).isEqualTo(0);
    assertThat(tuLimitSchema.path("minimum").intValue()).isEqualTo(1);
    assertThat(tuLimitSchema.path("maximum").intValue()).isEqualTo(200);
    assertThat(tuLimitSchema.path("default").intValue()).isEqualTo(50);
  }

  private JsonNode parameterSchema(JsonNode root, String path, String parameterName) {
    for (JsonNode parameter : root.path("paths").path(path).path("get").path("parameters")) {
      if (parameterName.equals(parameter.path("name").stringValue())) {
        return parameter.path("schema");
      }
    }
    throw new AssertionError("Missing OpenAPI parameter: " + parameterName + " for " + path);
  }
}
