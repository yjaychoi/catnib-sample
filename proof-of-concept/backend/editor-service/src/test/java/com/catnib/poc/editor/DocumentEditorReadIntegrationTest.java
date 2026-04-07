package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.catnib.poc.contracts.documentio.DeleteSourcePackageRequest;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyRequest;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyResponse;
import com.catnib.poc.contracts.documentio.ImportSourcePackageRequest;
import com.catnib.poc.contracts.documentio.ImportSourcePackageResponse;
import com.catnib.poc.contracts.documentio.PackagePartSummary;
import com.catnib.poc.contracts.documentio.ReinsertionSlotSummary;
import com.catnib.poc.editor.domain.document.DocumentSourceTokenCodec;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.dto.documentimport.DocumentImportSummary;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@BaseSpringBootNoKafkaTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
@DisplayName("Document editor read integration")
class DocumentEditorReadIntegrationTest extends AbstractEditorPostgresTest {

  static final String TENANT_ID = "00000000-0000-0000-0000-000000000002";
  static final String OWNER_USER_ID = "00000000-0000-0000-0000-000000000002";
  static final String OWNER_WRITE_TOKEN = "owner-write-token";

  @TestConfiguration
  static class JwtDecoderOverrideConfig {
    @Bean
    @Primary
    JwtDecoder testJwtDecoder() {
      return token -> {
        if (!OWNER_WRITE_TOKEN.equals(token)) {
          throw new BadJwtException("Unknown test token: " + token);
        }
        return Jwt.withTokenValue(token)
            .header("alg", "none")
            .claim("sub", OWNER_USER_ID)
            .claim("user_id", OWNER_USER_ID)
            .claim("tenant_id", TENANT_ID)
            .claim("scope", "read write")
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(3600))
            .build();
      };
    }
  }

  @LocalServerPort private int port;

  @Autowired private ProjectRepository projectRepository;
  @Autowired private DataSource dataSource;

  @MockitoBean
  private Function<ImportSourcePackageRequest, ImportSourcePackageResponse> importSourcePackage;

  @MockitoBean
  private Function<GetSourcePackageTopologyRequest, GetSourcePackageTopologyResponse>
      getSourcePackageTopology;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private Function<DeleteSourcePackageRequest, ?> deleteSourcePackage;

  private final JsonMapper jsonMapper = JsonMapper.builder().build();

  private WebTestClient webTestClient;
  private JdbcTemplate jdbcTemplate;

  @BeforeEach
  void setUp() {
    webTestClient =
        WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + port)
            .responseTimeout(Duration.ofSeconds(30))
            .build();
    jdbcTemplate = new JdbcTemplate(dataSource);

    jdbcTemplate.update("DELETE FROM segment_annotations");
    jdbcTemplate.update("DELETE FROM segments");
    jdbcTemplate.update("DELETE FROM segmentation_versions");
    jdbcTemplate.update("DELETE FROM branch_slot_content");
    jdbcTemplate.update("DELETE FROM text_branches");
    jdbcTemplate.update("DELETE FROM documents");
    jdbcTemplate.update("DELETE FROM resource_role_bindings");
    projectRepository.deleteAll();
  }

  @Test
  void listDocumentsIsProjectScopedAndSearchable() {
    ProjectSummary primaryProject = createProject("Primary Project");
    ProjectSummary secondaryProject = createProject("Secondary Project");

    DocumentImportSummary primaryDocument =
        importDocument(
            primaryProject.id(),
            "budget-report.docx",
            "en-US",
            List.of(
                "Alpha budget is approved.",
                "Budget is still pending review.",
                "Timeline changed yesterday.",
                "Budget risk remains."));
    importDocument(
        secondaryProject.id(), "secondary-report.docx", "en-US", List.of("Second project row."));

    JsonNode response =
        getJson(
            uriBuilder ->
                uriBuilder
                    .path("/api/projects/{projectId}/documents")
                    .queryParam("search", "BUDGET")
                    .build(primaryProject.id()));

    assertThat(response.path("offset").intValue()).isEqualTo(0);
    assertThat(response.path("limit").intValue()).isEqualTo(50);
    assertThat(response.path("total").longValue()).isEqualTo(1);
    assertThat(response.path("items")).hasSize(1);
    assertThat(response.path("items").get(0).path("id").asText())
        .isEqualTo(primaryDocument.documentId().toString());
    assertThat(response.path("items").get(0).path("name").asText()).isEqualTo("budget-report.docx");
    assertThat(response.path("items").get(0).path("segmentCount").longValue()).isEqualTo(4);
  }

  @Test
  void editorBootstrapReturnsDocumentStateAndInitialSegmentPage() {
    ProjectSummary project = createProject("Editor Bootstrap Project");
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "editor-bootstrap.docx",
            "en-US",
            List.of(
                "Alpha budget is approved.",
                "Budget is still pending review.",
                "Timeline changed yesterday.",
                "Budget risk remains."));

    JsonNode response =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/editor",
            project.id(),
            document.documentId());

    assertThat(response.path("document").path("id").asText())
        .isEqualTo(document.documentId().toString());
    assertThat(response.path("document").path("sourceBranchId").asText())
        .isEqualTo(document.sourceBranchId().toString());
    assertThat(response.path("document").path("activeSegmentationId").asText())
        .isEqualTo(document.activeSegmentationId().toString());
    assertThat(response.path("document").path("segmentCount").longValue()).isEqualTo(4);

    assertThat(response.path("referenceData").path("scenes")).isEmpty();
    assertThat(response.path("referenceData").path("characters")).isEmpty();
    assertThat(response.path("referenceData").path("relationships")).isEmpty();

    assertThat(response.path("sourceBranch").path("branchId").asText())
        .isEqualTo(document.sourceBranchId().toString());
    assertThat(response.path("sourceBranch").path("activeSegmentationId").asText())
        .isEqualTo(document.activeSegmentationId().toString());

    assertThat(response.path("activeSegmentation").path("segmentationId").asText())
        .isEqualTo(document.activeSegmentationId().toString());
    assertThat(response.path("activeSegmentation").path("segmentCount").longValue()).isEqualTo(4);

    assertThat(response.path("segments").path("total").longValue()).isEqualTo(4);
    assertThat(response.path("segments").path("items")).hasSize(4);
    assertThat(response.path("segments").path("items").get(0).path("ordinal").intValue())
        .isEqualTo(1);
    assertThat(response.path("segments").path("items").get(0).path("sourceText").asText())
        .isEqualTo("Alpha budget is approved.");
  }

  @Test
  void segmentListAndMatchQueriesSupportVirtualizedBrowsingAndFilteredMatchCycling() {
    ProjectSummary project = createProject("Segment Query Project");
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "segment-query.docx",
            "en-US",
            List.of(
                "Alpha budget is approved.",
                "Budget is still pending review.",
                "Timeline changed yesterday.",
                "Budget risk remains."));

    JsonNode paged =
        getJson(
            uriBuilder ->
                uriBuilder
                    .path(
                        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments")
                    .queryParam("offset", 1)
                    .queryParam("limit", 2)
                    .build(project.id(), document.documentId(), document.activeSegmentationId()));

    assertThat(paged.path("offset").intValue()).isEqualTo(1);
    assertThat(paged.path("limit").intValue()).isEqualTo(2);
    assertThat(paged.path("total").longValue()).isEqualTo(4);
    assertThat(paged.path("items")).hasSize(2);
    assertThat(paged.path("items").get(0).path("ordinal").intValue()).isEqualTo(2);
    assertThat(paged.path("items").get(1).path("ordinal").intValue()).isEqualTo(3);

    JsonNode filtered =
        getJson(
            uriBuilder ->
                uriBuilder
                    .path(
                        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments")
                    .queryParam("filter", "pending")
                    .build(project.id(), document.documentId(), document.activeSegmentationId()));

    assertThat(filtered.path("total").longValue()).isEqualTo(1);
    assertThat(filtered.path("items")).hasSize(1);
    assertThat(filtered.path("items").get(0).path("sourceText").asText())
        .isEqualTo("Budget is still pending review.");

    JsonNode matches =
        getJson(
            uriBuilder ->
                uriBuilder
                    .path(
                        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/search-matches")
                    .queryParam("search", "budget")
                    .build(project.id(), document.documentId(), document.activeSegmentationId()));

    assertThat(matches.path("total").longValue()).isEqualTo(4);
    assertThat(matches.path("indices")).hasSize(3);
    assertThat(matches.path("indices").get(0).longValue()).isEqualTo(0L);
    assertThat(matches.path("indices").get(1).longValue()).isEqualTo(1L);
    assertThat(matches.path("indices").get(2).longValue()).isEqualTo(3L);

    JsonNode filteredMatches =
        getJson(
            uriBuilder ->
                uriBuilder
                    .path(
                        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/search-matches")
                    .queryParam("search", "budget")
                    .queryParam("filter", "pending")
                    .build(project.id(), document.documentId(), document.activeSegmentationId()));

    assertThat(filteredMatches.path("total").longValue()).isEqualTo(1);
    assertThat(filteredMatches.path("indices")).hasSize(1);
    assertThat(filteredMatches.path("indices").get(0).longValue()).isEqualTo(0L);

    webTestClient
        .get()
        .uri(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            UUID.randomUUID())
        .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
        .exchange()
        .expectStatus()
        .isNotFound();
  }

  @Test
  void segmentAnnotationEndpointsRoundTripMetadata() {
    ProjectSummary project = createProject("Annotation Project");
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "annotation.docx",
            "en-US",
            List.of("Alpha budget is approved.", "Budget is still pending review."));

    JsonNode firstPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            document.activeSegmentationId());
    String segmentId = firstPage.path("items").get(0).path("segmentId").asText();

    JsonNode blankAnnotation =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/annotation",
            project.id(),
            document.documentId(),
            document.activeSegmentationId(),
            UUID.fromString(segmentId));

    assertThat(blankAnnotation.path("segmentId").asText()).isEqualTo(segmentId);
    assertThat(blankAnnotation.path("labels")).isEmpty();
    assertThat(blankAnnotation.path("scene").isNull()).isTrue();

    JsonNode updated =
        putJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/annotation",
            """
            {
              "scene": "budget-review",
              "speaker": "Team Lead",
              "listener": "Finance",
              "politeness": "formal",
              "period": "contemporary",
              "labels": ["critical", "finance"]
            }
            """,
            project.id(),
            document.documentId(),
            document.activeSegmentationId(),
            UUID.fromString(segmentId));

    assertThat(updated.path("scene").asText()).isEqualTo("budget-review");
    assertThat(updated.path("speaker").asText()).isEqualTo("Team Lead");
    assertThat(updated.path("labels")).hasSize(2);
    assertThat(updated.path("labels").get(0).asText()).isEqualTo("critical");
    assertThat(updated.path("labels").get(1).asText()).isEqualTo("finance");

    JsonNode roundTripped =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/annotation",
            project.id(),
            document.documentId(),
            document.activeSegmentationId(),
            UUID.fromString(segmentId));

    assertThat(roundTripped).isEqualTo(updated);

    webTestClient
        .get()
        .uri(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/annotation",
            project.id(),
            document.documentId(),
            UUID.randomUUID(),
            UUID.fromString(segmentId))
        .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
        .exchange()
        .expectStatus()
        .isNotFound();
  }

  @Test
  void splitAndJoinMutationsReplaceTheActiveSegmentation() {
    ProjectSummary project = createProject("Split Join Project");
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "split-join.docx",
            "en-US",
            List.of("Alpha budget is approved. Timeline changed yesterday."));

    JsonNode initialPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            document.activeSegmentationId());
    JsonNode originalRow = initialPage.path("items").get(0);
    String originalSourceText = originalRow.path("sourceText").asText();
    String splitTokenId =
        DocumentSourceTokenCodec.tokenize(originalSourceText).stream()
            .filter(token -> token.value().contains("approved."))
            .findFirst()
            .orElseThrow()
            .tokenId();

    JsonNode split =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
            """
            {
              "afterSourceTokenId": "%s",
              "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
            }
            """
                .formatted(splitTokenId),
            project.id(),
            document.documentId(),
            document.activeSegmentationId(),
            UUID.fromString(originalRow.path("segmentId").asText()));

    UUID splitSegmentationId = UUID.fromString(split.path("segmentationId").asText());
    UUID leftSegmentId = UUID.fromString(split.path("leftSegmentId").asText());
    assertThat(split.path("coordinateSpace").asText())
        .isEqualTo("UNICODE_CODE_POINT_END_EXCLUSIVE");
    assertThat(split.path("staleTranslationCount").intValue()).isEqualTo(0);

    JsonNode splitPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            splitSegmentationId);
    assertThat(splitPage.path("total").longValue()).isEqualTo(2);
    assertThat(splitPage.path("items").get(0).path("sourceText").asText().trim())
        .isEqualTo("Alpha budget is approved.");
    assertThat(splitPage.path("items").get(1).path("sourceText").asText())
        .isEqualTo("Timeline changed yesterday.");
    assertThat(splitPage.path("items").get(0).path("joinAllowedWithNext").asBoolean()).isTrue();

    JsonNode splitBootstrap =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/editor",
            project.id(),
            document.documentId());
    assertThat(splitBootstrap.path("activeSegmentation").path("segmentationId").asText())
        .isEqualTo(splitSegmentationId.toString());

    JsonNode join =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/join-next",
            null,
            project.id(),
            document.documentId(),
            splitSegmentationId,
            leftSegmentId);

    UUID joinedSegmentationId = UUID.fromString(join.path("segmentationId").asText());
    assertThat(join.path("staleTranslationCount").intValue()).isEqualTo(0);

    JsonNode joinedPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            joinedSegmentationId);
    assertThat(joinedPage.path("total").longValue()).isEqualTo(1);
    assertThat(joinedPage.path("items").get(0).path("sourceText").asText())
        .isEqualTo(originalSourceText);

    JsonNode joinedBootstrap =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/editor",
            project.id(),
            document.documentId());
    assertThat(joinedBootstrap.path("activeSegmentation").path("segmentationId").asText())
        .isEqualTo(joinedSegmentationId.toString());
  }

  @Test
  void resegmentRestoresSlotGeometryAfterManualSplit() {
    ProjectSummary project = createProject("Resegment Project");
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "resegment.docx",
            "en-US",
            List.of("Alpha budget is approved. Timeline changed yesterday."));

    JsonNode initialPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            document.activeSegmentationId());
    JsonNode originalRow = initialPage.path("items").get(0);
    String originalSourceText = originalRow.path("sourceText").asText();
    String splitTokenId =
        DocumentSourceTokenCodec.tokenize(originalSourceText).stream()
            .filter(token -> token.value().contains("approved."))
            .findFirst()
            .orElseThrow()
            .tokenId();

    JsonNode split =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
            """
            {
              "afterSourceTokenId": "%s"
            }
            """
                .formatted(splitTokenId),
            project.id(),
            document.documentId(),
            document.activeSegmentationId(),
            UUID.fromString(originalRow.path("segmentId").asText()));

    UUID splitSegmentationId = UUID.fromString(split.path("segmentationId").asText());

    JsonNode resegmented =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/resegment",
            null,
            project.id(),
            document.documentId(),
            splitSegmentationId);

    UUID resegmentedSegmentationId = UUID.fromString(resegmented.path("segmentationId").asText());
    assertThat(resegmented.path("staleTranslationCount").intValue()).isEqualTo(0);

    JsonNode resegmentedPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            resegmentedSegmentationId);
    assertThat(resegmentedPage.path("total").longValue()).isEqualTo(1);
    assertThat(resegmentedPage.path("items").get(0).path("sourceText").asText())
        .isEqualTo(originalSourceText);
    assertThat(resegmentedPage.path("items").get(0).path("stringId").asText()).isEqualTo("slot-1");
    assertThat(resegmentedPage.path("items").get(0).path("joinAllowedWithNext").asBoolean())
        .isFalse();

    JsonNode resegmentedBootstrap =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/editor",
            project.id(),
            document.documentId());
    assertThat(resegmentedBootstrap.path("activeSegmentation").path("segmentationId").asText())
        .isEqualTo(resegmentedSegmentationId.toString());
  }

  private ProjectSummary createProject(String name) {
    ProjectSummary body =
        webTestClient
            .post()
            .uri("/api/projects")
            .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"name\":\"" + name + "\"}")
            .exchange()
            .expectStatus()
            .isCreated()
            .expectBody(ProjectSummary.class)
            .returnResult()
            .getResponseBody();
    assertThat(body).isNotNull();
    return Objects.requireNonNull(body);
  }

  private DocumentImportSummary importDocument(
      UUID projectId, String documentName, String sourceLang, List<String> sourceRows) {
    UUID sourcePackageId = UUID.randomUUID();
    when(importSourcePackage.apply(any()))
        .thenReturn(
            ImportSourcePackageResponse.newBuilder()
                .setSourcePackageId(sourcePackageId.toString())
                .setFormatKind("docx")
                .setSkeletonChecksum("checksum-" + documentName)
                .build());
    when(getSourcePackageTopology.apply(any()))
        .thenReturn(
            GetSourcePackageTopologyResponse.newBuilder()
                .setSourcePackageId(sourcePackageId.toString())
                .setSourceLang(sourceLang)
                .setFormatKind("docx")
                .addPackageParts(packagePart(sourceRows))
                .build());

    DocumentImportSummary body =
        webTestClient
            .post()
            .uri("/api/projects/{projectId}/document-imports", projectId)
            .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(
                """
                {
                  "blobPath": "incoming/%s",
                  "documentName": "%s",
                  "sourceLang": "%s",
                  "targetLang": "fr-FR"
                }
                """
                    .formatted(documentName, documentName, sourceLang))
            .exchange()
            .expectStatus()
            .isCreated()
            .expectBody(DocumentImportSummary.class)
            .returnResult()
            .getResponseBody();

    assertThat(body).isNotNull();
    return Objects.requireNonNull(body);
  }

  private PackagePartSummary packagePart(List<String> sourceRows) {
    PackagePartSummary.Builder builder =
        PackagePartSummary.newBuilder()
            .setPackagePartId(UUID.randomUUID().toString())
            .setName("word/document.xml")
            .setOrdinal(1)
            .setReinsertionSlotCount(sourceRows.size());

    for (int index = 0; index < sourceRows.size(); index++) {
      builder.addReinsertionSlots(slotSummary(index + 1, sourceRows.get(index), sourceRows.size()));
    }
    return builder.build();
  }

  private ReinsertionSlotSummary slotSummary(int ordinal, String sourcePlainText, int total) {
    return ReinsertionSlotSummary.newBuilder()
        .setReinsertionSlotId(UUID.randomUUID().toString())
        .setOrdinal(ordinal)
        .setBoundaryBefore(ordinal == 1 ? "NONE" : "HARD")
        .setBoundaryAfter(ordinal == total ? "NONE" : "HARD")
        .setSourcePlainText(sourcePlainText)
        .setSourceCodedText(sourcePlainText)
        .setSourceFingerprint("fp-" + ordinal)
        .setFmtReinsertionCapable(false)
        .setStringId("slot-" + ordinal)
        .build();
  }

  private JsonNode getJson(String pathTemplate, Object... uriVariables) {
    return parseJson(
        Objects.requireNonNull(
            webTestClient
                .get()
                .uri(pathTemplate, uriVariables)
                .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody()));
  }

  private JsonNode getJson(
      java.util.function.Function<org.springframework.web.util.UriBuilder, java.net.URI>
          uriFunction) {
    return parseJson(
        Objects.requireNonNull(
            webTestClient
                .get()
                .uri(uriFunction)
                .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody()));
  }

  private JsonNode putJson(String pathTemplate, String body, Object... uriVariables) {
    return parseJson(
        Objects.requireNonNull(
            webTestClient
                .put()
                .uri(pathTemplate, uriVariables)
                .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody()));
  }

  private JsonNode postJson(String pathTemplate, @Nullable String body, Object... uriVariables) {
    WebTestClient.RequestBodySpec request =
        webTestClient
            .post()
            .uri(pathTemplate, uriVariables)
            .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN));

    WebTestClient.ResponseSpec response;
    if (body == null) {
      response = request.exchange();
    } else {
      response = request.contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange();
    }

    return parseJson(
        Objects.requireNonNull(
            response
                .expectStatus()
                .isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody()));
  }

  private JsonNode parseJson(String body) {
    try {
      return jsonMapper.readTree(body);
    } catch (Exception ex) {
      throw new IllegalStateException("Failed to parse JSON body", ex);
    }
  }
}
