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
  void listDocumentsIncludesWorkflowRootReadiness() {
    ProjectSummary project = createProject("Workflow Readiness Project");
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "workflow-readiness.docx",
            "en-US",
            List.of("Alpha budget is approved.", "Budget is still pending review."));

    JsonNode initialList = getJson("/api/projects/{projectId}/documents", project.id());
    JsonNode initialRoot = initialList.path("items").get(0).path("workflowRoots").get(0);
    assertThat(initialRoot.path("handoffComplete").asBoolean()).isFalse();
    assertThat(initialRoot.path("handoffReady").asBoolean()).isFalse();
    assertThat(initialRoot.path("exportReady").asBoolean()).isFalse();
    assertThat(initialRoot.path("readinessReason").asText())
        .isEqualTo("Every row must be confirmed before handoff.");

    JsonNode initialStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"The first sentence.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(initialStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"The second sentence.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(initialStep.path("rows").get(1).path("sourceSegmentId").asText()));
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
        null,
        project.id(),
        document.documentId(),
        document.initialTranslationStepId());

    JsonNode materializedList = getJson("/api/projects/{projectId}/documents", project.id());
    JsonNode materializedRoot = materializedList.path("items").get(0).path("workflowRoots").get(0);
    assertThat(materializedRoot.path("handoffComplete").asBoolean()).isTrue();
    assertThat(materializedRoot.path("handoffReady").asBoolean()).isFalse();
    assertThat(materializedRoot.path("exportReady").asBoolean()).isTrue();
    assertThat(materializedRoot.path("readinessReason").asText()).isEqualTo("Ready");
  }

  @Test
  void upstreamTargetEditsMarkOnlyAffectedDownstreamPivotRowsStale() {
    ProjectSummary project = createProject("Downstream Stale Propagation Project");
    DocumentImportSummary document =
        importDocument(
            project.id(), "downstream-stale.docx", "ko-KR", List.of("첫 번째 문장입니다.", "두 번째 문장입니다."));

    JsonNode initialStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"The first sentence.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(initialStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"The second sentence.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(initialStep.path("rows").get(1).path("sourceSegmentId").asText()));

    JsonNode handoff =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    JsonNode pivotCreate =
        parseJson(
            Objects.requireNonNull(
                webTestClient
                    .post()
                    .uri(
                        "/api/projects/{projectId}/documents/{documentId}/translation-steps",
                        project.id(),
                        document.documentId())
                    .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(
                        """
                        {
                          "sourceBranchId": "%s",
                          "targetLang": "de-DE"
                        }
                        """
                            .formatted(handoff.path("targetBranchId").asText()))
                    .exchange()
                    .expectStatus()
                    .isCreated()
                    .expectBody(String.class)
                    .returnResult()
                    .getResponseBody()));

    UUID pivotStepId = UUID.fromString(pivotCreate.path("stepId").asText());
    JsonNode initialPivotStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            pivotStepId);
    assertThat(initialPivotStep.path("step").path("sourceLang").asText()).isEqualTo("fr-FR");
    assertThat(initialPivotStep.path("rows").get(0).path("sourceText").asText())
        .isEqualTo("The first sentence.");
    assertThat(initialPivotStep.path("rows").get(1).path("sourceText").asText())
        .isEqualTo("The second sentence.");

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"The first sentence changed.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(initialStep.path("rows").get(0).path("sourceSegmentId").asText()));

    JsonNode downstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            pivotStepId);

    assertThat(downstreamStep.path("step").path("status").asText()).isEqualTo("STALE");
    assertThat(downstreamStep.path("step").path("hasSourceChanges").asBoolean()).isTrue();
    assertThat(downstreamStep.path("rows").get(0).path("sourceText").asText())
        .isEqualTo("The first sentence changed.");
    assertThat(downstreamStep.path("rows").get(0).path("sourceChanged").asBoolean()).isTrue();
    assertThat(downstreamStep.path("rows").get(1).path("sourceText").asText())
        .isEqualTo("The second sentence.");
    assertThat(downstreamStep.path("rows").get(1).path("sourceChanged").asBoolean()).isFalse();

    JsonNode documentList = getJson("/api/projects/{projectId}/documents", project.id());
    JsonNode pivotRoot = findWorkflowRoot(documentList, "fr-FR", "de-DE");
    assertThat(pivotRoot.path("status").asText()).isEqualTo("STALE");
    assertThat(pivotRoot.path("handoffReady").asBoolean()).isFalse();
    assertThat(pivotRoot.path("exportReady").asBoolean()).isFalse();
  }

  @Test
  void downstreamPivotRowsCanJoinBackAfterManualSplitWithinTheSameSlot() {
    ProjectSummary project = createProject("Downstream Pivot Joinability Project");
    DocumentImportSummary document =
        importDocument(
            project.id(), "downstream-pivot-joinable.docx", "ko-KR", List.of("첫 번째 문장입니다."));

    JsonNode initialStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    UUID upstreamSegmentId =
        UUID.fromString(initialStep.path("rows").get(0).path("sourceSegmentId").asText());

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Alpha Beta\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        upstreamSegmentId);

    JsonNode upstreamHandoff =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    JsonNode pivotCreate =
        parseJson(
            Objects.requireNonNull(
                webTestClient
                    .post()
                    .uri(
                        "/api/projects/{projectId}/documents/{documentId}/translation-steps",
                        project.id(),
                        document.documentId())
                    .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(
                        """
                        {
                          "sourceBranchId": "%s",
                          "targetLang": "de-DE"
                        }
                        """
                            .formatted(upstreamHandoff.path("targetBranchId").asText()))
                    .exchange()
                    .expectStatus()
                    .isCreated()
                    .expectBody(String.class)
                    .returnResult()
                    .getResponseBody()));

    UUID pivotStepId = UUID.fromString(pivotCreate.path("stepId").asText());
    JsonNode pivotStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            pivotStepId);
    UUID pivotSegmentationId =
        UUID.fromString(pivotStep.path("step").path("sourceSegmentationId").asText());

    JsonNode initialPivotPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            pivotSegmentationId);
    JsonNode pivotRow = initialPivotPage.path("items").get(0);
    String splitTokenId =
        DocumentSourceTokenCodec.tokenize(pivotRow.path("sourceText").asText()).stream()
            .filter(token -> token.value().equals("Alpha"))
            .findFirst()
            .orElseThrow()
            .tokenId();

    JsonNode split =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split",
            """
            {
              "afterSourceTokenId": "%s",
              "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
            }
            """
                .formatted(splitTokenId),
            project.id(),
            document.documentId(),
            pivotStepId,
            pivotSegmentationId,
            UUID.fromString(pivotRow.path("segmentId").asText()));

    UUID splitSegmentationId = UUID.fromString(split.path("segmentationId").asText());
    JsonNode splitStepDetail =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            pivotStepId);
    assertThat(splitStepDetail.path("step").path("sourceSegmentationId").asText())
        .isEqualTo(splitSegmentationId.toString());

    JsonNode splitPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            splitSegmentationId);

    assertThat(splitPage.path("items")).hasSize(2);
    assertThat(splitPage.path("items").get(0).path("sourceText").asText()).isEqualTo("Alpha");
    assertThat(splitPage.path("items").get(1).path("sourceText").asText()).isEqualTo("Beta");
    assertThat(splitPage.path("items").get(0).path("joinAllowedWithNext").asBoolean()).isTrue();
    assertThat(splitPage.path("items").get(0).path("joinBlockedReason").isNull()).isTrue();

    JsonNode joined =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/join-next",
            null,
            project.id(),
            document.documentId(),
            pivotStepId,
            splitSegmentationId,
            UUID.fromString(splitPage.path("items").get(0).path("segmentId").asText()));

    UUID joinedSegmentationId = UUID.fromString(joined.path("segmentationId").asText());
    JsonNode joinedStepDetail =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            pivotStepId);
    assertThat(joinedStepDetail.path("step").path("sourceSegmentationId").asText())
        .isEqualTo(joinedSegmentationId.toString());

    JsonNode joinedPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            joinedSegmentationId);
    assertThat(joinedPage.path("items")).hasSize(1);
    assertThat(joinedPage.path("items").get(0).path("sourceText").asText()).isEqualTo("Alpha Beta");
  }

  @Test
  void downstreamPivotRowsPreserveCrossSlotJoinBlockingReasons() {
    ProjectSummary project = createProject("Downstream Pivot Hard Boundary Project");
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "downstream-pivot-hard-boundary.docx",
            "ko-KR",
            List.of("첫 번째 문장입니다.", "두 번째 문장입니다."));

    JsonNode initialStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"First sentence.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(initialStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Second sentence.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(initialStep.path("rows").get(1).path("sourceSegmentId").asText()));

    JsonNode upstreamHandoff =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    JsonNode pivotCreate =
        parseJson(
            Objects.requireNonNull(
                webTestClient
                    .post()
                    .uri(
                        "/api/projects/{projectId}/documents/{documentId}/translation-steps",
                        project.id(),
                        document.documentId())
                    .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(
                        """
                        {
                          "sourceBranchId": "%s",
                          "targetLang": "de-DE"
                        }
                        """
                            .formatted(upstreamHandoff.path("targetBranchId").asText()))
                    .exchange()
                    .expectStatus()
                    .isCreated()
                    .expectBody(String.class)
                    .returnResult()
                    .getResponseBody()));

    UUID pivotStepId = UUID.fromString(pivotCreate.path("stepId").asText());
    JsonNode pivotStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            pivotStepId);
    UUID pivotSegmentationId =
        UUID.fromString(pivotStep.path("step").path("sourceSegmentationId").asText());

    JsonNode pivotPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            pivotSegmentationId);

    assertThat(pivotPage.path("items")).hasSize(2);
    assertThat(pivotPage.path("items").get(0).path("joinAllowedWithNext").asBoolean()).isFalse();
    assertThat(pivotPage.path("items").get(0).path("joinBlockedReason").asText())
        .isEqualTo("Cross-slot joins are not allowed");
  }

  @Test
  void documentScopedSegmentationMutationsRejectPivotStepSegmentations() {
    ProjectSummary project = createProject("Document Route Ownership Project");
    DocumentImportSummary document =
        importDocument(
            project.id(), "document-route-ownership.docx", "ko-KR", List.of("첫 번째 문장입니다."));

    JsonNode initialStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    UUID upstreamSegmentId =
        UUID.fromString(initialStep.path("rows").get(0).path("sourceSegmentId").asText());

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Alpha Beta\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        upstreamSegmentId);

    JsonNode upstreamHandoff =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    JsonNode pivotCreate =
        parseJson(
            Objects.requireNonNull(
                webTestClient
                    .post()
                    .uri(
                        "/api/projects/{projectId}/documents/{documentId}/translation-steps",
                        project.id(),
                        document.documentId())
                    .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(
                        """
                        {
                          "sourceBranchId": "%s",
                          "targetLang": "de-DE"
                        }
                        """
                            .formatted(upstreamHandoff.path("targetBranchId").asText()))
                    .exchange()
                    .expectStatus()
                    .isCreated()
                    .expectBody(String.class)
                    .returnResult()
                    .getResponseBody()));

    UUID pivotStepId = UUID.fromString(pivotCreate.path("stepId").asText());
    JsonNode pivotStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            pivotStepId);
    UUID pivotSegmentationId =
        UUID.fromString(pivotStep.path("step").path("sourceSegmentationId").asText());

    JsonNode pivotPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            pivotSegmentationId);
    UUID pivotSegmentId =
        UUID.fromString(pivotPage.path("items").get(0).path("segmentId").asText());
    String splitTokenId =
        DocumentSourceTokenCodec.tokenize(
                pivotPage.path("items").get(0).path("sourceText").asText())
            .stream()
            .filter(token -> token.value().equals("Alpha"))
            .findFirst()
            .orElseThrow()
            .tokenId();

    webTestClient
        .post()
        .uri(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
            project.id(),
            document.documentId(),
            pivotSegmentationId,
            pivotSegmentId)
        .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(
            """
            {
              "afterSourceTokenId": "%s",
              "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
            }
            """
                .formatted(splitTokenId))
        .exchange()
        .expectStatus()
        .isNotFound();
  }

  @Test
  void stepScopedSplitLeavesSiblingSourceDerivedStepsIndependent() {
    ProjectSummary project = createProject("Sibling Step Independence Project");
    DocumentImportSummary document =
        importDocument(
            project.id(), "sibling-step-independence.docx", "en-US", List.of("Alpha Beta"));

    JsonNode siblingCreate =
        createTranslationStep(
            project.id(), document.documentId(), document.sourceBranchId(), "de-DE");
    UUID siblingStepId = UUID.fromString(siblingCreate.path("stepId").asText());

    JsonNode initialPrimaryStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    JsonNode initialSiblingStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            siblingStepId);
    UUID initialSiblingSegmentationId =
        UUID.fromString(initialSiblingStep.path("step").path("sourceSegmentationId").asText());

    String splitTokenId =
        DocumentSourceTokenCodec.tokenize(
                initialPrimaryStep.path("rows").get(0).path("sourceText").asText())
            .stream()
            .filter(token -> token.value().equals("Alpha"))
            .findFirst()
            .orElseThrow()
            .tokenId();

    JsonNode split =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split",
            """
            {
              "afterSourceTokenId": "%s",
              "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
            }
            """
                .formatted(splitTokenId),
            project.id(),
            document.documentId(),
            document.initialTranslationStepId(),
            UUID.fromString(initialPrimaryStep.path("step").path("sourceSegmentationId").asText()),
            UUID.fromString(
                initialPrimaryStep.path("rows").get(0).path("sourceSegmentId").asText()));

    UUID splitSegmentationId = UUID.fromString(split.path("segmentationId").asText());
    JsonNode mutatedPrimaryStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    JsonNode unchangedSiblingStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            siblingStepId);

    assertThat(mutatedPrimaryStep.path("step").path("sourceSegmentationId").asText())
        .isEqualTo(splitSegmentationId.toString());
    assertThat(stepSourceSegmentationMode(document.initialTranslationStepId()))
        .isEqualTo("STEP_OWNED");
    assertThat(mutatedPrimaryStep.path("rows")).hasSize(2);
    assertThat(mutatedPrimaryStep.path("rows").get(0).path("sourceText").asText())
        .isEqualTo("Alpha");
    assertThat(mutatedPrimaryStep.path("rows").get(1).path("sourceText").asText())
        .isEqualTo("Beta");

    assertThat(unchangedSiblingStep.path("step").path("sourceSegmentationId").asText())
        .isEqualTo(initialSiblingSegmentationId.toString());
    assertThat(stepSourceSegmentationMode(siblingStepId)).isEqualTo("FOLLOW_BRANCH");
    assertThat(unchangedSiblingStep.path("rows")).hasSize(1);
    assertThat(unchangedSiblingStep.path("rows").get(0).path("sourceText").asText())
        .isEqualTo("Alpha Beta");

    JsonNode editorBootstrap =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/editor",
            project.id(),
            document.documentId());
    assertThat(editorBootstrap.path("activeSegmentation").path("segmentationId").asText())
        .isEqualTo(document.activeSegmentationId().toString());
  }

  @Test
  void stepOwnedPivotSegmentationRebasesAfterUpstreamTargetEdit() {
    ProjectSummary project = createProject("Step Owned Pivot Rebase Project");
    DocumentImportSummary document =
        importDocument(
            project.id(), "step-owned-pivot-rebase.docx", "en-US", List.of("Alpha Beta"));

    JsonNode upstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    UUID upstreamSegmentId =
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText());

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Un Deux\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        upstreamSegmentId);

    JsonNode handoff =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    JsonNode pivotCreate =
        createTranslationStep(
            project.id(),
            document.documentId(),
            UUID.fromString(handoff.path("targetBranchId").asText()),
            "de-DE");
    UUID pivotStepId = UUID.fromString(pivotCreate.path("stepId").asText());

    JsonNode pivotStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            pivotStepId);
    UUID pivotSegmentationId =
        UUID.fromString(pivotStep.path("step").path("sourceSegmentationId").asText());

    String splitTokenId =
        DocumentSourceTokenCodec.tokenize(pivotStep.path("rows").get(0).path("sourceText").asText())
            .stream()
            .filter(token -> token.value().equals("Un"))
            .findFirst()
            .orElseThrow()
            .tokenId();

    JsonNode split =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split",
            """
            {
              "afterSourceTokenId": "%s",
              "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
            }
            """
                .formatted(splitTokenId),
            project.id(),
            document.documentId(),
            pivotStepId,
            pivotSegmentationId,
            UUID.fromString(pivotStep.path("rows").get(0).path("sourceSegmentId").asText()));
    UUID.fromString(split.path("segmentationId").asText());
    assertThat(stepSourceSegmentationMode(pivotStepId)).isEqualTo("STEP_OWNED");

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Un Nouveau Deux\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        upstreamSegmentId);

    JsonNode rebasedPivotStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            pivotStepId);

    assertThat(rebasedPivotStep.path("step").path("status").asText()).isEqualTo("STALE");
    assertThat(stepSourceSegmentationMode(pivotStepId)).isEqualTo("STEP_OWNED");
    assertThat(rebasedPivotStep.path("rows")).hasSize(2);
    assertThat(rebasedPivotStep.path("rows").get(0).path("sourceText").asText()).isEqualTo("Un");
    assertThat(rebasedPivotStep.path("rows").get(1).path("sourceText").asText())
        .isEqualTo("Nouveau Deux");
    assertThat(rebasedPivotStep.path("rows").get(1).path("sourceChanged").asBoolean()).isTrue();
  }

  @Test
  void downstreamSameSlotLaterRowsStayConfirmedWhenEarlierUpstreamTextLengthChanges() {
    ProjectSummary project = createProject("Downstream Same Slot Text Shift Project");
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "downstream-same-slot-shift.docx",
            "en-US",
            List.of("Alpha approved. Beta moved. Gamma remains."));

    JsonNode initialPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            document.activeSegmentationId());
    JsonNode originalRow = initialPage.path("items").get(0);
    String firstSplitTokenId =
        DocumentSourceTokenCodec.tokenize(originalRow.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("approved."))
            .findFirst()
            .orElseThrow()
            .tokenId();

    JsonNode firstSplit =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
            """
            {
              "afterSourceTokenId": "%s",
              "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
            }
            """
                .formatted(firstSplitTokenId),
            project.id(),
            document.documentId(),
            document.activeSegmentationId(),
            UUID.fromString(originalRow.path("segmentId").asText()));

    UUID firstSplitSegmentationId = UUID.fromString(firstSplit.path("segmentationId").asText());
    JsonNode firstSplitPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            firstSplitSegmentationId);
    JsonNode tailRow = firstSplitPage.path("items").get(1);
    String secondSplitTokenId =
        DocumentSourceTokenCodec.tokenize(tailRow.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("moved."))
            .findFirst()
            .orElseThrow()
            .tokenId();

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(secondSplitTokenId),
        project.id(),
        document.documentId(),
        firstSplitSegmentationId,
        UUID.fromString(tailRow.path("segmentId").asText()));

    JsonNode upstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    assertThat(upstreamStep.path("rows")).hasSize(3);

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"One done.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Two moved.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Three remains.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));

    JsonNode handoff =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    JsonNode pivotCreate =
        createTranslationStep(
            project.id(),
            document.documentId(),
            UUID.fromString(handoff.path("targetBranchId").asText()),
            "de-DE");
    UUID pivotStepId = UUID.fromString(pivotCreate.path("stepId").asText());

    JsonNode pivotStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            pivotStepId);
    assertThat(pivotStep.path("rows")).hasSize(3);

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Eins erledigt.\"}",
        project.id(),
        document.documentId(),
        pivotStepId,
        UUID.fromString(pivotStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Zwei verschoben.\"}",
        project.id(),
        document.documentId(),
        pivotStepId,
        UUID.fromString(pivotStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Drei bleibt.\"}",
        project.id(),
        document.documentId(),
        pivotStepId,
        UUID.fromString(pivotStep.path("rows").get(2).path("sourceSegmentId").asText()));

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"One is now done.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));

    JsonNode downstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            pivotStepId);

    assertThat(downstreamStep.path("rows")).hasSize(3);
    assertThat(downstreamStep.path("rows").get(0).path("sourceText").asText())
        .isEqualTo("One is now done.");
    assertThat(downstreamStep.path("rows").get(0).path("targetText").asText())
        .isEqualTo("Eins erledigt.");
    assertThat(downstreamStep.path("rows").get(0).path("sourceChanged").asBoolean()).isTrue();
    assertThat(downstreamStep.path("rows").get(0).path("status").asText()).isEqualTo("DRAFT");

    assertThat(downstreamStep.path("rows").get(1).path("sourceText").asText())
        .isEqualTo("Two moved.");
    assertThat(downstreamStep.path("rows").get(1).path("targetText").asText())
        .isEqualTo("Zwei verschoben.");
    assertThat(downstreamStep.path("rows").get(1).path("sourceChanged").asBoolean()).isFalse();
    assertThat(downstreamStep.path("rows").get(1).path("status").asText()).isEqualTo("CONFIRMED");

    assertThat(downstreamStep.path("rows").get(2).path("sourceText").asText())
        .isEqualTo("Three remains.");
    assertThat(downstreamStep.path("rows").get(2).path("targetText").asText())
        .isEqualTo("Drei bleibt.");
    assertThat(downstreamStep.path("rows").get(2).path("sourceChanged").asBoolean()).isFalse();
    assertThat(downstreamStep.path("rows").get(2).path("status").asText()).isEqualTo("CONFIRMED");
  }

  @Test
  void stepOwnedDownstreamLaterRowsStayConfirmedWhenEarlierUpstreamTextLengthChanges() {
    ProjectSummary project = createProject("Step Owned Downstream Same Slot Text Shift Project");
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "step-owned-downstream-same-slot-shift.docx",
            "en-US",
            List.of("Alpha approved. Beta moved. Gamma remains."));

    JsonNode initialPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            document.activeSegmentationId());
    JsonNode originalRow = initialPage.path("items").get(0);
    String firstSplitTokenId =
        DocumentSourceTokenCodec.tokenize(originalRow.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("approved."))
            .findFirst()
            .orElseThrow()
            .tokenId();

    JsonNode firstSplit =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
            """
            {
              "afterSourceTokenId": "%s",
              "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
            }
            """
                .formatted(firstSplitTokenId),
            project.id(),
            document.documentId(),
            document.activeSegmentationId(),
            UUID.fromString(originalRow.path("segmentId").asText()));

    UUID firstSplitSegmentationId = UUID.fromString(firstSplit.path("segmentationId").asText());
    JsonNode firstSplitPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            firstSplitSegmentationId);
    JsonNode tailRow = firstSplitPage.path("items").get(1);
    String secondSplitTokenId =
        DocumentSourceTokenCodec.tokenize(tailRow.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("moved."))
            .findFirst()
            .orElseThrow()
            .tokenId();

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(secondSplitTokenId),
        project.id(),
        document.documentId(),
        firstSplitSegmentationId,
        UUID.fromString(tailRow.path("segmentId").asText()));

    JsonNode upstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    assertThat(upstreamStep.path("rows")).hasSize(3);

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"One done.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Two moved.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Three remains.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));

    JsonNode handoff =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    JsonNode pivotCreate =
        createTranslationStep(
            project.id(),
            document.documentId(),
            UUID.fromString(handoff.path("targetBranchId").asText()),
            "de-DE");
    UUID pivotStepId = UUID.fromString(pivotCreate.path("stepId").asText());

    JsonNode pivotStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            pivotStepId);
    UUID pivotSegmentationId =
        UUID.fromString(pivotStep.path("step").path("sourceSegmentationId").asText());
    assertThat(pivotStep.path("rows")).hasSize(3);

    String stepSplitTokenId =
        DocumentSourceTokenCodec.tokenize(pivotStep.path("rows").get(0).path("sourceText").asText())
            .stream()
            .filter(token -> token.value().equals("One"))
            .findFirst()
            .orElseThrow()
            .tokenId();

    JsonNode stepSplit =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split",
            """
            {
              "afterSourceTokenId": "%s",
              "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
            }
            """
                .formatted(stepSplitTokenId),
            project.id(),
            document.documentId(),
            pivotStepId,
            pivotSegmentationId,
            UUID.fromString(pivotStep.path("rows").get(0).path("sourceSegmentId").asText()));

    JsonNode stepJoined =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/join-next",
            null,
            project.id(),
            document.documentId(),
            pivotStepId,
            UUID.fromString(stepSplit.path("segmentationId").asText()),
            UUID.fromString(stepSplit.path("leftSegmentId").asText()));
    assertThat(stepSourceSegmentationMode(pivotStepId)).isEqualTo("STEP_OWNED");

    JsonNode stepOwnedPivotStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            pivotStepId);
    assertThat(stepOwnedPivotStep.path("rows")).hasSize(3);
    assertThat(stepJoined.path("segmentationId").asText())
        .isEqualTo(stepOwnedPivotStep.path("step").path("sourceSegmentationId").asText());

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Eins erledigt.\"}",
        project.id(),
        document.documentId(),
        pivotStepId,
        UUID.fromString(stepOwnedPivotStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Zwei verschoben.\"}",
        project.id(),
        document.documentId(),
        pivotStepId,
        UUID.fromString(stepOwnedPivotStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Drei bleibt.\"}",
        project.id(),
        document.documentId(),
        pivotStepId,
        UUID.fromString(stepOwnedPivotStep.path("rows").get(2).path("sourceSegmentId").asText()));

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"One is now done.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));

    JsonNode downstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            pivotStepId);

    assertThat(downstreamStep.path("rows")).hasSize(3);
    assertThat(downstreamStep.path("rows").get(0).path("sourceText").asText())
        .isEqualTo("One is now done.");
    assertThat(downstreamStep.path("rows").get(0).path("targetText").asText())
        .isEqualTo("Eins erledigt.");
    assertThat(downstreamStep.path("rows").get(0).path("sourceChanged").asBoolean()).isTrue();
    assertThat(downstreamStep.path("rows").get(0).path("status").asText()).isEqualTo("DRAFT");

    assertThat(downstreamStep.path("rows").get(1).path("sourceText").asText())
        .isEqualTo("Two moved.");
    assertThat(downstreamStep.path("rows").get(1).path("targetText").asText())
        .isEqualTo("Zwei verschoben.");
    assertThat(downstreamStep.path("rows").get(1).path("sourceChanged").asBoolean()).isFalse();
    assertThat(downstreamStep.path("rows").get(1).path("status").asText()).isEqualTo("CONFIRMED");

    assertThat(downstreamStep.path("rows").get(2).path("sourceText").asText())
        .isEqualTo("Three remains.");
    assertThat(downstreamStep.path("rows").get(2).path("targetText").asText())
        .isEqualTo("Drei bleibt.");
    assertThat(downstreamStep.path("rows").get(2).path("sourceChanged").asBoolean()).isFalse();
    assertThat(downstreamStep.path("rows").get(2).path("status").asText()).isEqualTo("CONFIRMED");
  }

  @Test
  void stepOwnedDownstreamLaterLocalSplitSurvivesEarlierSiblingTextLengthChange() {
    ProjectSummary project =
        createProject("Step Owned Downstream Later Local Split Text Shift Project");
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "step-owned-downstream-later-local-split.docx",
            "en-US",
            List.of("Alpha approved. Beta moved. Gamma remains."));

    JsonNode initialPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            document.activeSegmentationId());
    JsonNode originalRow = initialPage.path("items").get(0);
    String firstSplitTokenId =
        DocumentSourceTokenCodec.tokenize(originalRow.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("approved."))
            .findFirst()
            .orElseThrow()
            .tokenId();

    JsonNode firstSplit =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
            """
            {
              "afterSourceTokenId": "%s",
              "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
            }
            """
                .formatted(firstSplitTokenId),
            project.id(),
            document.documentId(),
            document.activeSegmentationId(),
            UUID.fromString(originalRow.path("segmentId").asText()));

    UUID firstSplitSegmentationId = UUID.fromString(firstSplit.path("segmentationId").asText());
    JsonNode firstSplitPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            firstSplitSegmentationId);
    JsonNode tailRow = firstSplitPage.path("items").get(1);
    String secondSplitTokenId =
        DocumentSourceTokenCodec.tokenize(tailRow.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("moved."))
            .findFirst()
            .orElseThrow()
            .tokenId();

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(secondSplitTokenId),
        project.id(),
        document.documentId(),
        firstSplitSegmentationId,
        UUID.fromString(tailRow.path("segmentId").asText()));

    JsonNode upstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    assertThat(upstreamStep.path("rows")).hasSize(3);

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"One done.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Two moved.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Three remains.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));

    JsonNode handoff =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    JsonNode pivotCreate =
        createTranslationStep(
            project.id(),
            document.documentId(),
            UUID.fromString(handoff.path("targetBranchId").asText()),
            "de-DE");
    UUID pivotStepId = UUID.fromString(pivotCreate.path("stepId").asText());

    JsonNode pivotStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            pivotStepId);
    UUID pivotSegmentationId =
        UUID.fromString(pivotStep.path("step").path("sourceSegmentationId").asText());
    assertThat(pivotStep.path("rows")).hasSize(3);

    String stepSplitTokenId =
        DocumentSourceTokenCodec.tokenize(pivotStep.path("rows").get(2).path("sourceText").asText())
            .stream()
            .filter(token -> token.value().equals("Three"))
            .findFirst()
            .orElseThrow()
            .tokenId();

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(stepSplitTokenId),
        project.id(),
        document.documentId(),
        pivotStepId,
        pivotSegmentationId,
        UUID.fromString(pivotStep.path("rows").get(2).path("sourceSegmentId").asText()));
    assertThat(stepSourceSegmentationMode(pivotStepId)).isEqualTo("STEP_OWNED");

    JsonNode stepOwnedPivotStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            pivotStepId);
    assertThat(stepOwnedPivotStep.path("rows")).hasSize(4);

    String preservedThirdSourceText =
        stepOwnedPivotStep.path("rows").get(2).path("sourceText").asText();
    String preservedFourthSourceText =
        stepOwnedPivotStep.path("rows").get(3).path("sourceText").asText();

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Eins erledigt.\"}",
        project.id(),
        document.documentId(),
        pivotStepId,
        UUID.fromString(stepOwnedPivotStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Zwei verschoben.\"}",
        project.id(),
        document.documentId(),
        pivotStepId,
        UUID.fromString(stepOwnedPivotStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Drei.\"}",
        project.id(),
        document.documentId(),
        pivotStepId,
        UUID.fromString(stepOwnedPivotStep.path("rows").get(2).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Bleibt.\"}",
        project.id(),
        document.documentId(),
        pivotStepId,
        UUID.fromString(stepOwnedPivotStep.path("rows").get(3).path("sourceSegmentId").asText()));

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"One is now done.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));

    JsonNode downstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            pivotStepId);

    assertThat(downstreamStep.path("rows")).hasSize(4);
    assertThat(downstreamStep.path("rows").get(0).path("sourceText").asText())
        .isEqualTo("One is now done.");
    assertThat(downstreamStep.path("rows").get(0).path("targetText").asText())
        .isEqualTo("Eins erledigt.");
    assertThat(downstreamStep.path("rows").get(0).path("sourceChanged").asBoolean()).isTrue();
    assertThat(downstreamStep.path("rows").get(0).path("status").asText()).isEqualTo("DRAFT");

    assertThat(downstreamStep.path("rows").get(1).path("sourceText").asText())
        .isEqualTo("Two moved.");
    assertThat(downstreamStep.path("rows").get(1).path("targetText").asText())
        .isEqualTo("Zwei verschoben.");
    assertThat(downstreamStep.path("rows").get(1).path("sourceChanged").asBoolean()).isFalse();
    assertThat(downstreamStep.path("rows").get(1).path("status").asText()).isEqualTo("CONFIRMED");

    assertThat(downstreamStep.path("rows").get(2).path("sourceText").asText())
        .isEqualTo(preservedThirdSourceText);
    assertThat(downstreamStep.path("rows").get(2).path("targetText").asText()).isEqualTo("Drei.");
    assertThat(downstreamStep.path("rows").get(2).path("sourceChanged").asBoolean()).isFalse();
    assertThat(downstreamStep.path("rows").get(2).path("status").asText()).isEqualTo("CONFIRMED");

    assertThat(downstreamStep.path("rows").get(3).path("sourceText").asText())
        .isEqualTo(preservedFourthSourceText);
    assertThat(downstreamStep.path("rows").get(3).path("targetText").asText()).isEqualTo("Bleibt.");
    assertThat(downstreamStep.path("rows").get(3).path("sourceChanged").asBoolean()).isFalse();
    assertThat(downstreamStep.path("rows").get(3).path("status").asText()).isEqualTo("CONFIRMED");
  }

  @Test
  void
      materializedDownstreamKeepsLaterSameSlotSiblingWhenEarlierUpstreamSiblingSplitsAfterHandoff() {
    ProjectSummary project = createProject("Materialized Downstream Later Sibling Split Project");
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "later-sibling-split.docx",
            "en-US",
            List.of(
                "Client demo tomorrow.",
                "Lead said. Budget pending. Materials scattered.",
                "Final warning."));

    JsonNode initialPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            document.activeSegmentationId());
    JsonNode originalMiddleRow = initialPage.path("items").get(1);
    String initialSplitTokenId =
        DocumentSourceTokenCodec.tokenize(originalMiddleRow.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("pending."))
            .findFirst()
            .orElseThrow()
            .tokenId();

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(initialSplitTokenId),
        project.id(),
        document.documentId(),
        document.activeSegmentationId(),
        UUID.fromString(originalMiddleRow.path("segmentId").asText()));

    JsonNode upstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    assertThat(upstreamStep.path("rows")).hasSize(4);

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Demo client demain.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Le chef a parlé. Le budget est en attente.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Les matériaux sont éparpillés.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Avertissement final.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(3).path("sourceSegmentId").asText()));

    JsonNode upstreamHandoff =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    JsonNode downstreamCreate =
        createTranslationStep(
            project.id(),
            document.documentId(),
            UUID.fromString(upstreamHandoff.path("targetBranchId").asText()),
            "de-DE");
    UUID downstreamStepId = UUID.fromString(downstreamCreate.path("stepId").asText());
    JsonNode downstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(downstreamStep.path("rows")).hasSize(4);

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Kundendemo morgen.\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Der Leiter sprach. Das Budget steht aus.\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Die Unterlagen sind verstreut.\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Letzte Warnung.\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(3).path("sourceSegmentId").asText()));

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
        null,
        project.id(),
        document.documentId(),
        downstreamStepId);

    JsonNode currentSourcePage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            UUID.fromString(
                getJson(
                        "/api/projects/{projectId}/documents/{documentId}/editor",
                        project.id(),
                        document.documentId())
                    .path("activeSegmentation")
                    .path("segmentationId")
                    .asText()));
    assertThat(currentSourcePage.path("items")).hasSize(4);
    JsonNode firstSameSlotSibling = currentSourcePage.path("items").get(1);
    String laterSplitTokenId =
        DocumentSourceTokenCodec.tokenize(firstSameSlotSibling.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("said."))
            .findFirst()
            .orElseThrow()
            .tokenId();

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(laterSplitTokenId),
        project.id(),
        document.documentId(),
        UUID.fromString(firstSameSlotSibling.path("segmentationId").asText()),
        UUID.fromString(firstSameSlotSibling.path("segmentId").asText()));

    JsonNode rebasedDownstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(rebasedDownstreamStep.path("rows")).hasSize(5);
    assertThat(rebasedDownstreamStep.path("rows").get(1).path("sourceText").asText())
        .isEqualTo("Le chef a parlé. Le budget est en attente.");
    assertThat(rebasedDownstreamStep.path("rows").get(2).path("sourceText").asText())
        .isEqualTo("Le chef a parlé. Le budget est en attente.");
    assertThat(rebasedDownstreamStep.path("rows").get(3).path("sourceText").asText())
        .isEqualTo("Les matériaux sont éparpillés.");
    assertThat(rebasedDownstreamStep.path("rows").get(3).path("targetText").asText())
        .isEqualTo("Die Unterlagen sind verstreut.");
    assertThat(rebasedDownstreamStep.path("rows").get(3).path("status").asText())
        .isEqualTo("CONFIRMED");
    assertThat(rebasedDownstreamStep.path("rows").get(4).path("sourceText").asText())
        .isEqualTo("Avertissement final.");
    assertThat(rebasedDownstreamStep.path("rows").get(4).path("targetText").asText())
        .isEqualTo("Letzte Warnung.");
    assertThat(rebasedDownstreamStep.path("rows").get(4).path("status").asText())
        .isEqualTo("CONFIRMED");
  }

  @Test
  void materializedDownstreamKeepsLaterSiblingWhenUpstreamStepOwnedSiblingSplitsAfterHandoff() {
    ProjectSummary project =
        createProject("Materialized Downstream Step Owned Upstream Split Project");
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "step-owned-upstream-sibling-split.docx",
            "ko-KR",
            List.of(
                "내일 고객 데모가 있다.",
                "팀장은 “기능을 더 넣자”라고 말했다.<ph:linebreak;_id=1;_class=explicit-event/>하지만 "
                    + "<fmt:size=10.5pt>예산은 <fmt:fonts=\"Malgun Gothic\">아<fmt:bold>"
                    + "<fmt:underline=single>직</fmt:size=10.5pt> 확정되지</fmt:underline=single>"
                    + "</fmt:bold> 않았다</fmt:fonts=\"Malgun Gothic\">."
                    + "<ph:linebreak;_id=7;_class=explicit-event/>자료가 "
                    + "<fmt:italic>흩어져 있어서, 먼저 </fmt:italic>정리하지 않으면 "
                    + "<fmt:highlight=0000FF>아무것도 찾을 수 없다고 </fmt:highlight=0000FF>나는 말했다.",
                "모두가 지치자 누군가 “이러다 출시가 늦겠다”라고 경고했다."));

    JsonNode initialUpstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    UUID initialUpstreamSegmentationId =
        UUID.fromString(initialUpstreamStep.path("step").path("sourceSegmentationId").asText());
    String initialSplitTokenId =
        DocumentSourceTokenCodec.tokenize(
                initialUpstreamStep.path("rows").get(1).path("sourceText").asText())
            .stream()
            .filter(token -> token.value().contains("_id=7"))
            .findFirst()
            .orElseThrow()
            .tokenId();

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(initialSplitTokenId),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        initialUpstreamSegmentationId,
        UUID.fromString(initialUpstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));

    JsonNode upstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    assertThat(stepSourceSegmentationMode(document.initialTranslationStepId()))
        .isEqualTo("STEP_OWNED");
    assertThat(upstreamStep.path("rows")).hasSize(4);

    String budgetTarget =
        "The budget still isn’t approved.<ph:linebreak;_id=1;_class=explicit-event/>"
            + "Even so, the team lead said, “Let’s add more features.”";
    String materialsTarget =
        "Unless we organize things first, we won’t be able to find anything, because the materials are scattered. ";

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"The client demo is tomorrow.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(budgetTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(materialsTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"The release would slip.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(3).path("sourceSegmentId").asText()));

    JsonNode upstreamHandoff =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    JsonNode downstreamCreate =
        createTranslationStep(
            project.id(),
            document.documentId(),
            UUID.fromString(upstreamHandoff.path("targetBranchId").asText()),
            "de-DE");
    UUID downstreamStepId = UUID.fromString(downstreamCreate.path("stepId").asText());
    JsonNode downstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(downstreamStep.path("rows")).hasSize(4);

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Die Kundendemo ist morgen.\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Das Budget ist noch nicht freigegeben.\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Die Unterlagen sind verstreut.\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Der Release würde sich verzögern.\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(3).path("sourceSegmentId").asText()));
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
        null,
        project.id(),
        document.documentId(),
        downstreamStepId);

    JsonNode stepOwnedSeedDownstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    UUID downstreamSegmentationId =
        UUID.fromString(
            stepOwnedSeedDownstreamStep.path("step").path("sourceSegmentationId").asText());
    String downstreamSplitTokenId =
        DocumentSourceTokenCodec.tokenize(
                stepOwnedSeedDownstreamStep.path("rows").get(0).path("sourceText").asText())
            .stream()
            .filter(token -> token.value().equals("client"))
            .findFirst()
            .orElseThrow()
            .tokenId();
    JsonNode downstreamSplit =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split",
            """
            {
              "afterSourceTokenId": "%s",
              "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
            }
            """
                .formatted(downstreamSplitTokenId),
            project.id(),
            document.documentId(),
            downstreamStepId,
            downstreamSegmentationId,
            UUID.fromString(
                stepOwnedSeedDownstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/join-next",
        null,
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamSplit.path("segmentationId").asText()),
        UUID.fromString(downstreamSplit.path("leftSegmentId").asText()));
    assertThat(stepSourceSegmentationMode(downstreamStepId)).isEqualTo("STEP_OWNED");

    JsonNode currentUpstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    UUID currentUpstreamSegmentationId =
        UUID.fromString(currentUpstreamStep.path("step").path("sourceSegmentationId").asText());
    String laterSplitTokenId =
        DocumentSourceTokenCodec.tokenize(
                currentUpstreamStep.path("rows").get(1).path("sourceText").asText())
            .stream()
            .filter(token -> token.value().contains("_id=1"))
            .findFirst()
            .orElseThrow()
            .tokenId();

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(laterSplitTokenId),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        currentUpstreamSegmentationId,
        UUID.fromString(currentUpstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));

    JsonNode rebasedDownstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(rebasedDownstreamStep.path("rows")).hasSize(5);
    assertThat(rebasedDownstreamStep.path("rows").get(1).path("sourceText").asText())
        .isEqualTo(budgetTarget);
    assertThat(rebasedDownstreamStep.path("rows").get(2).path("sourceText").asText())
        .isEqualTo(budgetTarget);
    assertThat(rebasedDownstreamStep.path("rows").get(3).path("sourceText").asText())
        .isEqualTo(materialsTarget);
    assertThat(rebasedDownstreamStep.path("rows").get(3).path("targetText").asText())
        .isEqualTo("Die Unterlagen sind verstreut.");
    assertThat(rebasedDownstreamStep.path("rows").get(3).path("status").asText())
        .isEqualTo("CONFIRMED");
    JsonNode rebasedDownstreamSegments =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            UUID.fromString(
                rebasedDownstreamStep.path("step").path("sourceSegmentationId").asText()));
    assertThat(rebasedDownstreamSegments.path("items")).hasSize(5);
    assertThat(rebasedDownstreamSegments.path("items").get(3).path("sourceText").asText())
        .isEqualTo(materialsTarget);
  }

  @Test
  void materializedDownstreamKeepsProofLaterSiblingWhenEarlierMarkupSiblingSplitsAfterHandoff() {
    ProjectSummary project = createProject("Materialized Downstream Proof Markup Split Project");
    String proofMiddle =
        "팀장은 “기능을 더 넣자”라고 말했다.<ph:linebreak;_id=1;_class=explicit-event/>하지만 "
            + "<fmt:size=10.5pt>예산은 <fmt:fonts=\"Malgun Gothic\">아<fmt:bold><fmt:underline=single>직"
            + "</fmt:size=10.5pt> 확정되지</fmt:underline=single></fmt:bold> 않았다"
            + "</fmt:fonts=\"Malgun Gothic\">.<ph:linebreak;_id=7;_class=explicit-event/>자료가 "
            + "<fmt:italic>흩어져 있어서, 먼저 </fmt:italic>정리하지 않으면 "
            + "<fmt:highlight=0000FF>아무것도 찾을 수 없다고 </fmt:highlight=0000FF>나는 말했다.";
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "proof-markup-sibling-split.docx",
            "ko-KR",
            List.of(
                "내일 고객 데모가 있다.",
                proofMiddle,
                "모두가 <fmt:size=14pt>지치자 <fmt:color=FF0000>누군가 </fmt:size=14pt>“이러다 "
                    + "</fmt:color=FF0000>출시가 늦겠다”라고 경고했다.<ph:linebreak;_id=4;_class=explicit-event/>"
                    + "그래서 우리는 오늘은 세 가지만 정하고 나머지는 다음 회의로 미루기로 했다."));

    JsonNode initialPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            document.activeSegmentationId());
    JsonNode originalMiddleRow = initialPage.path("items").get(1);
    String initialSplitTokenId =
        DocumentSourceTokenCodec.tokenize(originalMiddleRow.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("_id=7"))
            .findFirst()
            .orElseThrow()
            .tokenId();

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(initialSplitTokenId),
        project.id(),
        document.documentId(),
        document.activeSegmentationId(),
        UUID.fromString(originalMiddleRow.path("segmentId").asText()));

    JsonNode upstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    assertThat(upstreamStep.path("rows")).hasSize(4);

    String budgetTarget =
        "The <fmt:size=10.5pt>budget <fmt:fonts=\"Malgun Gothic\">st<fmt:bold>"
            + "<fmt:underline=single>ill</fmt:size=10.5pt> isn’t</fmt:underline=single>"
            + "</fmt:bold> approved</fmt:fonts=\"Malgun Gothic\">."
            + "<ph:linebreak;_id=1;_class=explicit-event/>Even so, the team lead said, "
            + "“Let’s add more features.”";
    String materialsTarget =
        "Unless we organize things first, we <fmt:highlight=0000FF>won’t be able to find anything"
            + "</fmt:highlight=0000FF>, because the <fmt:italic>materials are scattered</fmt:italic>. ";
    String warningTarget =
        "We agreed to decide on only three items today and push the rest to the next meeting."
            + "<ph:linebreak;_id=4;_class=explicit-event/>By then everyone was "
            + "<fmt:size=14pt>worn out, and <fmt:color=FF0000>someone</fmt:size=14pt> warned"
            + "</fmt:color=FF0000> the release would slip.";

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"The client demo is tomorrow.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(budgetTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(materialsTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(warningTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(3).path("sourceSegmentId").asText()));

    JsonNode upstreamHandoff =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    JsonNode downstreamCreate =
        createTranslationStep(
            project.id(),
            document.documentId(),
            UUID.fromString(upstreamHandoff.path("targetBranchId").asText()),
            "de-DE");
    UUID downstreamStepId = UUID.fromString(downstreamCreate.path("stepId").asText());
    JsonNode downstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(downstreamStep.path("rows")).hasSize(4);

    String germanBudget =
        "Das <fmt:size=10.5pt>Budget ist <fmt:fonts=\"Malgun Gothic\">no<fmt:bold>"
            + "<fmt:underline=single>ch</fmt:size=10.5pt> nicht</fmt:underline=single>"
            + "</fmt:bold> freigegeben</fmt:fonts=\"Malgun Gothic\">."
            + "<ph:linebreak;_id=1;_class=explicit-event/>Trotzdem sagte der Teamleiter: "
            + "„Lasst uns mehr Funktionen einbauen“.";
    String germanMaterials =
        "Wenn wir nicht zuerst Ordnung schaffen, <fmt:highlight=0000FF>finden wir gar nichts"
            + "</fmt:highlight=0000FF>. Weil die <fmt:italic>Unterlagen überall verstreut sind"
            + "</fmt:italic>, müssen wir zuerst aufräumen.";
    String germanWarning =
        "Als alle schon <fmt:size=14pt>erschöpft waren, warnte <fmt:color=FF0000>jemand"
            + "</fmt:color=FF0000></fmt:size=14pt>: „Sonst verzögert sich der Release.“"
            + "<ph:linebreak;_id=4;_class=explicit-event/>Darum beschlossen wir, heute nur drei "
            + "Punkte zu entscheiden und den Rest auf das nächste Treffen zu verschieben.";

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Die Kundendemo ist morgen.\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(germanBudget),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(germanMaterials),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(germanWarning),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(3).path("sourceSegmentId").asText()));
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
        null,
        project.id(),
        document.documentId(),
        downstreamStepId);

    JsonNode stepOwnedDownstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    UUID downstreamSegmentationId =
        UUID.fromString(stepOwnedDownstreamStep.path("step").path("sourceSegmentationId").asText());
    JsonNode joinedBudgetMaterials =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/join-next",
            null,
            project.id(),
            document.documentId(),
            downstreamStepId,
            downstreamSegmentationId,
            UUID.fromString(
                stepOwnedDownstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    JsonNode joinedDownstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(joinedDownstreamStep.path("rows")).hasSize(3);
    String joinedGermanBudgetMaterials =
        germanBudget + "<ph:linebreak;_id=7;_class=explicit-event/>" + germanMaterials;
    assertThat(joinedDownstreamStep.path("rows").get(1).path("targetText").asText())
        .isEqualTo(joinedGermanBudgetMaterials);

    String splitMaterialsBackOutTokenId =
        DocumentSourceTokenCodec.tokenize(
                joinedDownstreamStep.path("rows").get(1).path("sourceText").asText())
            .stream()
            .filter(token -> token.value().contains("features"))
            .findFirst()
            .orElseThrow()
            .tokenId();
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(splitMaterialsBackOutTokenId),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(joinedBudgetMaterials.path("segmentationId").asText()),
        UUID.fromString(joinedDownstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));

    JsonNode locallySplitDownstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(locallySplitDownstreamStep.path("rows")).hasSize(4);
    assertThat(locallySplitDownstreamStep.path("rows").get(2).path("sourceText").asText())
        .isEqualTo(materialsTarget);
    assertThat(locallySplitDownstreamStep.path("rows").get(1).path("targetText").asText())
        .isEqualTo(joinedGermanBudgetMaterials);
    assertThat(locallySplitDownstreamStep.path("rows").get(2).path("targetText").asText())
        .isEqualTo(joinedGermanBudgetMaterials);
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(germanBudget),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(
            locallySplitDownstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(germanMaterials),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(
            locallySplitDownstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));

    JsonNode beforeBudgetEditDownstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    String editedBudgetTarget = budgetTarget + " Updated upstream.";
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(editedBudgetTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));

    JsonNode afterBudgetEditDownstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(afterBudgetEditDownstreamStep.path("rows")).hasSize(4);
    assertThat(afterBudgetEditDownstreamStep.path("rows").get(1).path("sourceText").asText())
        .isEqualTo(editedBudgetTarget);
    assertThat(afterBudgetEditDownstreamStep.path("rows").get(1).path("targetText").asText())
        .isNotEmpty()
        .doesNotContain(germanMaterials);
    for (int rowIndex = 2;
        rowIndex < beforeBudgetEditDownstreamStep.path("rows").size();
        rowIndex += 1) {
      JsonNode beforeRow = beforeBudgetEditDownstreamStep.path("rows").get(rowIndex);
      JsonNode afterRow = afterBudgetEditDownstreamStep.path("rows").get(rowIndex);
      assertThat(afterRow.path("stringId").asText()).isEqualTo(beforeRow.path("stringId").asText());
      assertThat(afterRow.path("sourceText").asText())
          .isEqualTo(beforeRow.path("sourceText").asText());
      assertThat(afterRow.path("targetText").asText())
          .isEqualTo(beforeRow.path("targetText").asText());
      assertThat(afterRow.path("status").asText()).isEqualTo(beforeRow.path("status").asText());
      assertThat(afterRow.path("sourceChanged").asBoolean())
          .isEqualTo(beforeRow.path("sourceChanged").asBoolean());
    }

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(budgetTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));

    JsonNode beforeRowOneEditDownstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"The client demo is tomorrow..\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));

    JsonNode afterRowOneEditDownstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(afterRowOneEditDownstreamStep.path("rows")).hasSize(4);
    assertThat(afterRowOneEditDownstreamStep.path("rows").get(0).path("sourceText").asText())
        .isEqualTo("The client demo is tomorrow..");
    assertThat(afterRowOneEditDownstreamStep.path("rows").get(0).path("targetText").asText())
        .isEqualTo("Die Kundendemo ist morgen.");
    assertThat(afterRowOneEditDownstreamStep.path("rows").get(0).path("sourceChanged").asBoolean())
        .isTrue();
    assertThat(afterRowOneEditDownstreamStep.path("rows").get(0).path("status").asText())
        .isEqualTo("DRAFT");
    for (int rowIndex = 1;
        rowIndex < beforeRowOneEditDownstreamStep.path("rows").size();
        rowIndex += 1) {
      JsonNode beforeRow = beforeRowOneEditDownstreamStep.path("rows").get(rowIndex);
      JsonNode afterRow = afterRowOneEditDownstreamStep.path("rows").get(rowIndex);
      assertThat(afterRow.path("stringId").asText()).isEqualTo(beforeRow.path("stringId").asText());
      assertThat(afterRow.path("sourceText").asText())
          .isEqualTo(beforeRow.path("sourceText").asText());
      assertThat(afterRow.path("targetText").asText())
          .isEqualTo(beforeRow.path("targetText").asText());
      assertThat(afterRow.path("status").asText()).isEqualTo(beforeRow.path("status").asText());
      assertThat(afterRow.path("sourceChanged").asBoolean())
          .isEqualTo(beforeRow.path("sourceChanged").asBoolean());
      if (!beforeRow.path("targetText").asText().isEmpty()) {
        assertThat(afterRow.path("targetText").asText()).isNotEmpty();
      }
    }

    JsonNode currentSourcePage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            UUID.fromString(
                getJson(
                        "/api/projects/{projectId}/documents/{documentId}/editor",
                        project.id(),
                        document.documentId())
                    .path("activeSegmentation")
                    .path("segmentationId")
                    .asText()));
    JsonNode firstTu2Sibling = currentSourcePage.path("items").get(1);
    String laterSplitTokenId =
        DocumentSourceTokenCodec.tokenize(firstTu2Sibling.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("_id=1"))
            .findFirst()
            .orElseThrow()
            .tokenId();

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(laterSplitTokenId),
        project.id(),
        document.documentId(),
        UUID.fromString(firstTu2Sibling.path("segmentationId").asText()),
        UUID.fromString(firstTu2Sibling.path("segmentId").asText()));

    JsonNode rebasedDownstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(rebasedDownstreamStep.path("rows")).hasSize(5);
    assertThat(rebasedDownstreamStep.path("rows").get(1).path("sourceText").asText())
        .isEqualTo(budgetTarget);
    assertThat(rebasedDownstreamStep.path("rows").get(2).path("sourceText").asText())
        .isEqualTo(budgetTarget);
    assertThat(rebasedDownstreamStep.path("rows").get(1).path("targetText").asText()).isNotEmpty();
    assertThat(rebasedDownstreamStep.path("rows").get(2).path("targetText").asText()).isNotEmpty();
    assertThat(rebasedDownstreamStep.path("rows").get(1).path("targetText").asText())
        .doesNotContain(germanMaterials);
    assertThat(rebasedDownstreamStep.path("rows").get(2).path("targetText").asText())
        .doesNotContain(germanMaterials);
    assertThat(rebasedDownstreamStep.path("rows").get(3).path("sourceText").asText())
        .isEqualTo(materialsTarget);
    assertThat(rebasedDownstreamStep.path("rows").get(3).path("targetText").asText())
        .isEqualTo(germanMaterials);
    assertThat(rebasedDownstreamStep.path("rows").get(3).path("status").asText())
        .isEqualTo("CONFIRMED");
    assertThat(rebasedDownstreamStep.path("rows").get(4).path("sourceText").asText())
        .isEqualTo(warningTarget);
    assertThat(rebasedDownstreamStep.path("rows").get(4).path("targetText").asText())
        .isEqualTo(germanWarning);
    assertThat(rebasedDownstreamStep.path("rows").get(4).path("status").asText())
        .isEqualTo("CONFIRMED");
    JsonNode rebasedDownstreamSegments =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            UUID.fromString(
                rebasedDownstreamStep.path("step").path("sourceSegmentationId").asText()));
    assertThat(rebasedDownstreamSegments.path("items")).hasSize(5);
    assertThat(rebasedDownstreamSegments.path("items").get(3).path("sourceText").asText())
        .isEqualTo(materialsTarget);
    assertThat(rebasedDownstreamSegments.path("items").get(4).path("sourceText").asText())
        .isEqualTo(warningTarget);
  }

  @Test
  void proofCrossComponentLocalAliasDoesNotOverlapWhenUpstreamRowTwoSplits() {
    ProjectSummary project = createProject("Proof Cross Component Local Alias Split Project");
    String proofMiddle =
        "팀장은 “기능을 더 넣자”라고 말했다.<ph:linebreak;_id=1;_class=explicit-event/>하지만 "
            + "<fmt:size=10.5pt>예산은 <fmt:fonts=\"Malgun Gothic\">아<fmt:bold><fmt:underline=single>직"
            + "</fmt:size=10.5pt> 확정되지</fmt:underline=single></fmt:bold> 않았다"
            + "</fmt:fonts=\"Malgun Gothic\">.<ph:linebreak;_id=7;_class=explicit-event/>자료가 "
            + "<fmt:italic>흩어져 있어서, 먼저 </fmt:italic>정리하지 않으면 "
            + "<fmt:highlight=0000FF>아무것도 찾을 수 없다고 </fmt:highlight=0000FF>나는 말했다.";
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "proof-cross-component-local-alias-split.docx",
            "ko-KR",
            List.of(
                "내일 고객 데모가 있다.",
                proofMiddle,
                "모두가 <fmt:size=14pt>지치자 <fmt:color=FF0000>누군가 </fmt:size=14pt>“이러다 "
                    + "</fmt:color=FF0000>출시가 늦겠다”라고 경고했다.<ph:linebreak;_id=4;_class=explicit-event/>"
                    + "그래서 우리는 오늘은 세 가지만 정하고 나머지는 다음 회의로 미루기로 했다."));

    JsonNode sourcePage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            document.activeSegmentationId());
    JsonNode originalMiddleRow = sourcePage.path("items").get(1);
    String splitMaterialsTokenId =
        DocumentSourceTokenCodec.tokenize(originalMiddleRow.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("_id=7"))
            .findFirst()
            .orElseThrow()
            .tokenId();
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(splitMaterialsTokenId),
        project.id(),
        document.documentId(),
        document.activeSegmentationId(),
        UUID.fromString(originalMiddleRow.path("segmentId").asText()));

    JsonNode upstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    String budgetTarget =
        "The <fmt:size=10.5pt>budget <fmt:fonts=\"Malgun Gothic\">st<fmt:bold>"
            + "<fmt:underline=single>ill</fmt:size=10.5pt> isn’t</fmt:underline=single>"
            + "</fmt:bold> approved</fmt:fonts=\"Malgun Gothic\">."
            + "<ph:linebreak;_id=1;_class=explicit-event/>Even so, the team lead said, "
            + "“Let’s add more features.”";
    String unlessTarget =
        "Unless we organize things first, we <fmt:highlight=0000FF>won’t be able to find anything"
            + "</fmt:highlight=0000FF>, because the <fmt:italic>materials are scattered</fmt:italic>. ";
    String warningTarget =
        "We agreed to decide on only three items today and push the rest to the next meeting."
            + "<ph:linebreak;_id=4;_class=explicit-event/>By then everyone was "
            + "<fmt:size=14pt>worn out, and <fmt:color=FF0000>someone</fmt:size=14pt> warned"
            + "</fmt:color=FF0000> the release would slip.";
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"The client demo is tomorrow.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(budgetTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(unlessTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(warningTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(3).path("sourceSegmentId").asText()));
    JsonNode upstreamHandoff =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    JsonNode downstreamCreate =
        createTranslationStep(
            project.id(),
            document.documentId(),
            UUID.fromString(upstreamHandoff.path("targetBranchId").asText()),
            "de-DE");
    UUID downstreamStepId = UUID.fromString(downstreamCreate.path("stepId").asText());
    JsonNode downstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);

    String downstreamRowTwoSplitTokenId =
        DocumentSourceTokenCodec.tokenize(
                downstreamStep.path("rows").get(1).path("sourceText").asText())
            .stream()
            .filter(token -> token.value().contains("_id=1"))
            .findFirst()
            .orElseThrow()
            .tokenId();
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(downstreamRowTwoSplitTokenId),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("step").path("sourceSegmentationId").asText()),
        UUID.fromString(downstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    JsonNode splitBudgetDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    String downstreamUnlessSplitTokenId =
        DocumentSourceTokenCodec.tokenize(
                splitBudgetDownstream.path("rows").get(3).path("sourceText").asText())
            .stream()
            .filter(token -> token.value().contains("anything"))
            .findFirst()
            .orElseThrow()
            .tokenId();
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(downstreamUnlessSplitTokenId),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(splitBudgetDownstream.path("step").path("sourceSegmentationId").asText()),
        UUID.fromString(
            splitBudgetDownstream.path("rows").get(3).path("sourceSegmentId").asText()));
    JsonNode splitUnlessDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/join-next",
        null,
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(splitUnlessDownstream.path("step").path("sourceSegmentationId").asText()),
        UUID.fromString(
            splitUnlessDownstream.path("rows").get(2).path("sourceSegmentId").asText()));

    JsonNode finalDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(finalDownstream.path("rows")).hasSize(5);
    String germanWarning =
        "Als alle schon <fmt:size=14pt>erschöpft waren, warnte <fmt:color=FF0000>jemand"
            + "</fmt:color=FF0000></fmt:size=14pt>: „Sonst verzögert sich der Release.“"
            + "<ph:linebreak;_id=4;_class=explicit-event/>Darum beschlossen wir, heute nur drei Punkte "
            + "zu entscheiden und den Rest auf das nächste Treffen zu verschieben.";
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Die Kundendemo ist morgen.\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(finalDownstream.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget("Das Budget ist noch nicht freigegeben."),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(finalDownstream.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(
            "Trotzdem sagte der Teamleiter: „Lasst uns mehr Funktionen einbauen“, und ich erwiderte."),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(finalDownstream.path("rows").get(2).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget("Weil die Unterlagen überall verstreut sind, müssen wir zuerst aufräumen."),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(finalDownstream.path("rows").get(3).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(germanWarning),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(finalDownstream.path("rows").get(4).path("sourceSegmentId").asText()));
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
        null,
        project.id(),
        document.documentId(),
        downstreamStepId);

    JsonNode stepOwnedUpstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    JsonNode beforeRowOneEditDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"The client demo is tomorrow..\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(stepOwnedUpstream.path("rows").get(0).path("sourceSegmentId").asText()));
    JsonNode afterRowOneEditDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertNoDuplicateWorkflowSourceWindows(afterRowOneEditDownstream);
    assertNoGarbledWorkflowSource(afterRowOneEditDownstream);
    assertThat(afterRowOneEditDownstream.path("rows")).hasSize(5);
    assertThat(afterRowOneEditDownstream.path("rows").get(0).path("sourceText").asText())
        .isEqualTo("The client demo is tomorrow..");
    assertThat(afterRowOneEditDownstream.path("rows").get(0).path("targetText").asText())
        .isEqualTo(beforeRowOneEditDownstream.path("rows").get(0).path("targetText").asText());
    assertThat(afterRowOneEditDownstream.path("rows").get(0).path("status").asText())
        .isEqualTo("DRAFT");
    assertThat(afterRowOneEditDownstream.path("rows").get(0).path("sourceChanged").asBoolean())
        .isTrue();
    for (int rowIndex = 1; rowIndex < 5; rowIndex += 1) {
      assertWorkflowRowSourceAndTargetEqual(
          afterRowOneEditDownstream.path("rows").get(rowIndex),
          beforeRowOneEditDownstream.path("rows").get(rowIndex));
      assertThat(afterRowOneEditDownstream.path("rows").get(rowIndex).path("status").asText())
          .isEqualTo(beforeRowOneEditDownstream.path("rows").get(rowIndex).path("status").asText());
      assertThat(
              afterRowOneEditDownstream
                  .path("rows")
                  .get(rowIndex)
                  .path("sourceChanged")
                  .asBoolean())
          .isEqualTo(
              beforeRowOneEditDownstream
                  .path("rows")
                  .get(rowIndex)
                  .path("sourceChanged")
                  .asBoolean());
    }
    stepOwnedUpstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    JsonNode beforeUpstreamSplitDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    JsonNode upstreamRowTwo = stepOwnedUpstream.path("rows").get(1);
    String upstreamRowTwoSplitTokenId =
        DocumentSourceTokenCodec.tokenize(upstreamRowTwo.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("_id=1"))
            .findFirst()
            .orElseThrow()
            .tokenId();
    JsonNode upstreamSplit =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split",
            """
            {
              "afterSourceTokenId": "%s",
              "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
            }
            """
                .formatted(upstreamRowTwoSplitTokenId),
            project.id(),
            document.documentId(),
            document.initialTranslationStepId(),
            UUID.fromString(stepOwnedUpstream.path("step").path("sourceSegmentationId").asText()),
            UUID.fromString(upstreamRowTwo.path("sourceSegmentId").asText()));

    JsonNode rebasedDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(rebasedDownstream.path("rows")).hasSize(4);
    assertThat(rebasedDownstream.path("rows").get(1).path("targetText").asText()).isNotEmpty();
    assertThat(rebasedDownstream.path("rows").get(2).path("targetText").asText()).isNotEmpty();
    assertWorkflowRowSourceAndTargetEqual(
        rebasedDownstream.path("rows").get(0), beforeUpstreamSplitDownstream.path("rows").get(0));
    assertThat(rebasedDownstream.path("rows").get(1).path("sourceText").asText())
        .contains("The <fmt:size=10.5pt>budget")
        .contains("Even so");
    assertThat(rebasedDownstream.path("rows").get(2).path("sourceText").asText())
        .contains("Unless we organize things first")
        .doesNotContain("nts=\"Malg");
    assertThat(rebasedDownstream.path("rows").get(2).path("targetText").asText())
        .contains("Trotzdem sagte der Teamleiter")
        .contains("Unterlagen überall verstreut");
    assertThat(rebasedDownstream.path("rows").get(3).path("sourceText").asText())
        .isEqualTo(warningTarget);
    assertThat(rebasedDownstream.path("rows").get(3).path("targetText").asText())
        .isEqualTo(germanWarning);
    assertThat(rebasedDownstream.path("rows").get(3).path("status").asText())
        .isEqualTo("CONFIRMED");
    assertNoGarbledWorkflowSource(rebasedDownstream);

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/join-next",
        null,
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamSplit.path("segmentationId").asText()),
        UUID.fromString(upstreamSplit.path("leftSegmentId").asText()));

    JsonNode joinedBackDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(joinedBackDownstream.path("rows")).hasSize(4);
    assertWorkflowRowSourceAndTargetEqual(
        joinedBackDownstream.path("rows").get(0),
        beforeUpstreamSplitDownstream.path("rows").get(0));
    assertThat(joinedBackDownstream.path("rows").get(1).path("targetText").asText())
        .contains("Das Budget ist noch nicht freigegeben")
        .contains("Trotzdem sagte der Teamleiter")
        .contains("Unterlagen überall verstreut");
    assertThat(joinedBackDownstream.path("rows").get(1).path("sourceText").asText())
        .contains("Even so")
        .contains("The <fmt:size=10.5pt>budget");
    assertThat(joinedBackDownstream.path("rows").get(2).path("sourceText").asText())
        .contains("Unless we organize things first");
    assertThat(joinedBackDownstream.path("rows").get(2).path("targetText").asText())
        .contains("Trotzdem sagte der Teamleiter")
        .contains("Unterlagen überall verstreut");
    assertWorkflowRowSourceAndTargetEqual(
        joinedBackDownstream.path("rows").get(3),
        beforeUpstreamSplitDownstream.path("rows").get(4));
    assertNoGarbledWorkflowSource(joinedBackDownstream);
  }

  @Test
  void proofUpstreamSplitChildrenCanBeDraftedWithoutDuplicateDownstreamWindows() {
    ProjectSummary project = createProject("Proof Split Child Draft Rebase Project");
    String proofMiddle =
        "팀장은 “기능을 더 넣자”라고 말했다.<ph:linebreak;_id=1;_class=explicit-event/>하지만 "
            + "<fmt:size=10.5pt>예산은 <fmt:fonts=\"Malgun Gothic\">아<fmt:bold><fmt:underline=single>직"
            + "</fmt:size=10.5pt> 확정되지</fmt:underline=single></fmt:bold> 않았다"
            + "</fmt:fonts=\"Malgun Gothic\">.<ph:linebreak;_id=7;_class=explicit-event/>자료가 "
            + "<fmt:italic>흩어져 있어서, 먼저 </fmt:italic>정리하지 않으면 "
            + "<fmt:highlight=0000FF>아무것도 찾을 수 없다고 </fmt:highlight=0000FF>나는 말했다.";
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "proof-split-child-draft-rebase.docx",
            "ko-KR",
            List.of(
                "내일 고객 데모가 있다.",
                proofMiddle,
                "모두가 <fmt:size=14pt>지치자 <fmt:color=FF0000>누군가 </fmt:size=14pt>“이러다 "
                    + "</fmt:color=FF0000>출시가 늦겠다”라고 경고했다.<ph:linebreak;_id=4;_class=explicit-event/>"
                    + "그래서 우리는 오늘은 세 가지만 정하고 나머지는 다음 회의로 미루기로 했다."));

    JsonNode sourcePage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            document.activeSegmentationId());
    JsonNode originalMiddleRow = sourcePage.path("items").get(1);
    String splitMaterialsTokenId =
        DocumentSourceTokenCodec.tokenize(originalMiddleRow.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("_id=7"))
            .findFirst()
            .orElseThrow()
            .tokenId();
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(splitMaterialsTokenId),
        project.id(),
        document.documentId(),
        document.activeSegmentationId(),
        UUID.fromString(originalMiddleRow.path("segmentId").asText()));

    JsonNode upstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    String budgetTarget =
        "The <fmt:size=10.5pt>budget <fmt:fonts=\"Malgun Gothic\">st<fmt:bold>"
            + "<fmt:underline=single>ill</fmt:size=10.5pt> isn’t</fmt:underline=single>"
            + "</fmt:bold> approved</fmt:fonts=\"Malgun Gothic\">."
            + "<ph:linebreak;_id=1;_class=explicit-event/>Even so, the team lead said, "
            + "“Let’s add more features.”";
    String unlessTarget =
        "Unless we organize things first, we <fmt:highlight=0000FF>won’t be able to find anything"
            + "</fmt:highlight=0000FF>, because the <fmt:italic>materials are scattered</fmt:italic>. ";
    String warningTarget =
        "We agreed to decide on only three items today and push the rest to the next meeting."
            + "<ph:linebreak;_id=4;_class=explicit-event/>By then everyone was "
            + "<fmt:size=14pt>worn out, and <fmt:color=FF0000>someone</fmt:size=14pt> warned"
            + "</fmt:color=FF0000> the release would slip.";
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"The client demo is tomorrow.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(budgetTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(unlessTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(warningTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(3).path("sourceSegmentId").asText()));
    JsonNode upstreamHandoff =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    JsonNode downstreamCreate =
        createTranslationStep(
            project.id(),
            document.documentId(),
            UUID.fromString(upstreamHandoff.path("targetBranchId").asText()),
            "de-DE");
    UUID downstreamStepId = UUID.fromString(downstreamCreate.path("stepId").asText());
    JsonNode downstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);

    String downstreamRowTwoSplitTokenId =
        DocumentSourceTokenCodec.tokenize(
                downstreamStep.path("rows").get(1).path("sourceText").asText())
            .stream()
            .filter(token -> token.value().contains("_id=1"))
            .findFirst()
            .orElseThrow()
            .tokenId();
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(downstreamRowTwoSplitTokenId),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("step").path("sourceSegmentationId").asText()),
        UUID.fromString(downstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    JsonNode splitBudgetDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    String downstreamUnlessSplitTokenId =
        DocumentSourceTokenCodec.tokenize(
                splitBudgetDownstream.path("rows").get(3).path("sourceText").asText())
            .stream()
            .filter(token -> token.value().contains("anything"))
            .findFirst()
            .orElseThrow()
            .tokenId();
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(downstreamUnlessSplitTokenId),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(splitBudgetDownstream.path("step").path("sourceSegmentationId").asText()),
        UUID.fromString(
            splitBudgetDownstream.path("rows").get(3).path("sourceSegmentId").asText()));
    JsonNode splitUnlessDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/join-next",
        null,
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(splitUnlessDownstream.path("step").path("sourceSegmentationId").asText()),
        UUID.fromString(
            splitUnlessDownstream.path("rows").get(2).path("sourceSegmentId").asText()));

    JsonNode finalDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Die Kundendemo ist morgen.\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(finalDownstream.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget("Das Budget ist noch nicht freigegeben."),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(finalDownstream.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget("Trotzdem sagte der Teamleiter: „Lasst uns mehr Funktionen einbauen“"),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(finalDownstream.path("rows").get(2).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget("Weil die Unterlagen überall verstreut sind, müssen wir zuerst aufräumen."),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(finalDownstream.path("rows").get(3).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget("Darum beschlossen wir, heute nur drei Punkte zu entscheiden."),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(finalDownstream.path("rows").get(4).path("sourceSegmentId").asText()));
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
        null,
        project.id(),
        document.documentId(),
        downstreamStepId);

    JsonNode stepOwnedUpstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    JsonNode upstreamRowTwo = stepOwnedUpstream.path("rows").get(1);
    String upstreamRowTwoSplitTokenId =
        DocumentSourceTokenCodec.tokenize(upstreamRowTwo.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("_id=1"))
            .findFirst()
            .orElseThrow()
            .tokenId();
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(upstreamRowTwoSplitTokenId),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(stepOwnedUpstream.path("step").path("sourceSegmentationId").asText()),
        UUID.fromString(upstreamRowTwo.path("sourceSegmentId").asText()));

    JsonNode splitUpstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    String teamLeadOnlyTarget = "Even so, the team lead said, “Let’s add more features.”";
    patchJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(teamLeadOnlyTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(splitUpstream.path("rows").get(1).path("sourceSegmentId").asText()));
    JsonNode afterLeftDraft =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    String reorderedBudgetChildTarget =
        "The <fmt:size=10.5pt>budget <fmt:fonts=\"Malgun Gothic\">st<fmt:bold>"
            + "<fmt:underline=single>ill</fmt:size=10.5pt> isn’t</fmt:underline=single>"
            + "</fmt:bold> approved</fmt:fonts=\"Malgun Gothic\">.";
    patchJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(reorderedBudgetChildTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(afterLeftDraft.path("rows").get(2).path("sourceSegmentId").asText()));

    JsonNode afterChildDraftsDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertNoDuplicateWorkflowSourceWindows(afterChildDraftsDownstream);
    assertNoGarbledWorkflowSource(afterChildDraftsDownstream);
    assertThat(afterChildDraftsDownstream.path("rows")).hasSize(5);
    String collapsedAffectedGermanTarget =
        "Das Budget ist noch nicht freigegeben. "
            + "Trotzdem sagte der Teamleiter: „Lasst uns mehr Funktionen einbauen“ "
            + "Weil die Unterlagen überall verstreut sind, müssen wir zuerst aufräumen.";
    assertThat(afterChildDraftsDownstream.path("rows").get(1).path("sourceText").asText())
        .isEqualTo(teamLeadOnlyTarget);
    assertThat(afterChildDraftsDownstream.path("rows").get(2).path("sourceText").asText())
        .isEqualTo(reorderedBudgetChildTarget);
    assertThat(afterChildDraftsDownstream.path("rows").get(3).path("sourceText").asText())
        .isEqualTo(unlessTarget);
    for (int rowIndex = 1; rowIndex <= 3; rowIndex += 1) {
      JsonNode affectedRow = afterChildDraftsDownstream.path("rows").get(rowIndex);
      assertThat(affectedRow.path("targetText").asText()).isEqualTo(collapsedAffectedGermanTarget);
      assertThat(affectedRow.path("status").asText()).isEqualTo("DRAFT");
      assertThat(affectedRow.path("sourceChanged").asBoolean()).isTrue();
    }
    assertThat(afterChildDraftsDownstream.path("rows").get(4).path("status").asText())
        .isEqualTo("CONFIRMED");

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(teamLeadOnlyTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(afterLeftDraft.path("rows").get(1).path("sourceSegmentId").asText()));
    JsonNode afterLeftConfirm =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(reorderedBudgetChildTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(afterLeftConfirm.path("rows").get(2).path("sourceSegmentId").asText()));

    JsonNode afterChildConfirmsDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertNoDuplicateWorkflowSourceWindows(afterChildConfirmsDownstream);
    assertNoGarbledWorkflowSource(afterChildConfirmsDownstream);
    assertThat(afterChildConfirmsDownstream.path("rows")).hasSize(5);
    assertThat(afterChildConfirmsDownstream.path("rows").get(1).path("sourceText").asText())
        .isEqualTo(teamLeadOnlyTarget);
    assertThat(afterChildConfirmsDownstream.path("rows").get(2).path("sourceText").asText())
        .isEqualTo(reorderedBudgetChildTarget);
    assertThat(afterChildConfirmsDownstream.path("rows").get(3).path("sourceText").asText())
        .isEqualTo(unlessTarget);
    for (int rowIndex = 1; rowIndex <= 3; rowIndex += 1) {
      JsonNode affectedRow = afterChildConfirmsDownstream.path("rows").get(rowIndex);
      assertThat(affectedRow.path("targetText").asText()).isEqualTo(collapsedAffectedGermanTarget);
      assertThat(affectedRow.path("status").asText()).isEqualTo("DRAFT");
      assertThat(affectedRow.path("sourceChanged").asBoolean()).isTrue();
    }
    assertThat(afterChildConfirmsDownstream.path("rows").get(4).path("status").asText())
        .isEqualTo("CONFIRMED");
  }

  @Test
  void proofUpstreamJoinRebuildsDownstreamRegionWithoutDuplicatingJoinedSourceText() {
    ProjectSummary project = createProject("Proof Upstream Join Rebase Project");
    String proofMiddle =
        "팀장은 “기능을 더 넣자”라고 말했다.<ph:linebreak;_id=1;_class=explicit-event/>하지만 "
            + "<fmt:size=10.5pt>예산은 <fmt:fonts=\"Malgun Gothic\">아<fmt:bold><fmt:underline=single>직"
            + "</fmt:size=10.5pt> 확정되지</fmt:underline=single></fmt:bold> 않았다"
            + "</fmt:fonts=\"Malgun Gothic\">.<ph:linebreak;_id=7;_class=explicit-event/>자료가 "
            + "<fmt:italic>흩어져 있어서, 먼저 </fmt:italic>정리하지 않으면 "
            + "<fmt:highlight=0000FF>아무것도 찾을 수 없다고 </fmt:highlight=0000FF>나는 말했다.";
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "proof-upstream-join-rebase.docx",
            "ko-KR",
            List.of(
                "내일 고객 데모가 있다.",
                proofMiddle,
                "모두가 <fmt:size=14pt>지치자 <fmt:color=FF0000>누군가 </fmt:size=14pt>“이러다 "
                    + "</fmt:color=FF0000>출시가 늦겠다”라고 경고했다.<ph:linebreak;_id=4;_class=explicit-event/>"
                    + "그래서 우리는 오늘은 세 가지만 정하고 나머지는 다음 회의로 미루기로 했다."));

    JsonNode sourcePage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            document.activeSegmentationId());
    JsonNode originalMiddleRow = sourcePage.path("items").get(1);
    String splitMaterialsTokenId =
        DocumentSourceTokenCodec.tokenize(originalMiddleRow.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("_id=7"))
            .findFirst()
            .orElseThrow()
            .tokenId();
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(splitMaterialsTokenId),
        project.id(),
        document.documentId(),
        document.activeSegmentationId(),
        UUID.fromString(originalMiddleRow.path("segmentId").asText()));

    JsonNode upstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    String budgetTarget =
        "The <fmt:size=10.5pt>budget <fmt:fonts=\"Malgun Gothic\">st<fmt:bold>"
            + "<fmt:underline=single>ill</fmt:size=10.5pt> isn’t</fmt:underline=single>"
            + "</fmt:bold> approved</fmt:fonts=\"Malgun Gothic\">."
            + "<ph:linebreak;_id=1;_class=explicit-event/>Even so, the team lead said, "
            + "“Let’s add more features.”";
    String unlessTarget =
        "Unless we organize things first, we <fmt:highlight=0000FF>won’t be able to find anything"
            + "</fmt:highlight=0000FF>, because the <fmt:italic>materials are scattered</fmt:italic>. ";
    String warningTarget =
        "We agreed to decide on only three items today and push the rest to the next meeting."
            + "<ph:linebreak;_id=4;_class=explicit-event/>By then everyone was "
            + "<fmt:size=14pt>worn out, and <fmt:color=FF0000>someone</fmt:size=14pt> warned"
            + "</fmt:color=FF0000> the release would slip.";
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"The client demo is tomorrow.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(budgetTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(unlessTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(warningTarget),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(3).path("sourceSegmentId").asText()));
    JsonNode upstreamHandoff =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    JsonNode downstreamCreate =
        createTranslationStep(
            project.id(),
            document.documentId(),
            UUID.fromString(upstreamHandoff.path("targetBranchId").asText()),
            "de-DE");
    UUID downstreamStepId = UUID.fromString(downstreamCreate.path("stepId").asText());
    JsonNode downstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);

    String downstreamRowTwoSplitTokenId =
        DocumentSourceTokenCodec.tokenize(
                downstreamStep.path("rows").get(1).path("sourceText").asText())
            .stream()
            .filter(token -> token.value().contains("_id=1"))
            .findFirst()
            .orElseThrow()
            .tokenId();
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(downstreamRowTwoSplitTokenId),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("step").path("sourceSegmentationId").asText()),
        UUID.fromString(downstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    JsonNode splitBudgetDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    String downstreamUnlessSplitTokenId =
        DocumentSourceTokenCodec.tokenize(
                splitBudgetDownstream.path("rows").get(3).path("sourceText").asText())
            .stream()
            .filter(token -> token.value().contains("anything"))
            .findFirst()
            .orElseThrow()
            .tokenId();
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(downstreamUnlessSplitTokenId),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(splitBudgetDownstream.path("step").path("sourceSegmentationId").asText()),
        UUID.fromString(
            splitBudgetDownstream.path("rows").get(3).path("sourceSegmentId").asText()));
    JsonNode splitUnlessDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/join-next",
        null,
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(splitUnlessDownstream.path("step").path("sourceSegmentationId").asText()),
        UUID.fromString(
            splitUnlessDownstream.path("rows").get(2).path("sourceSegmentId").asText()));

    JsonNode finalDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    String germanWarning =
        "Als alle schon <fmt:size=14pt>erschöpft waren, warnte <fmt:color=FF0000>jemand"
            + "</fmt:color=FF0000></fmt:size=14pt>: „Sonst verzögert sich der Release.“"
            + "<ph:linebreak;_id=4;_class=explicit-event/>Darum beschlossen wir, heute nur drei Punkte "
            + "zu entscheiden und den Rest auf das nächste Treffen zu verschieben.";
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Die Kundendemo ist morgen.\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(finalDownstream.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget("Das Budget ist noch nicht freigegeben."),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(finalDownstream.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget("Trotzdem sagte der Teamleiter: „Lasst uns mehr Funktionen einbauen“"),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(finalDownstream.path("rows").get(2).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget("Weil die Unterlagen überall verstreut sind, müssen wir zuerst aufräumen."),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(finalDownstream.path("rows").get(3).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        jsonTarget(germanWarning),
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(finalDownstream.path("rows").get(4).path("sourceSegmentId").asText()));
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
        null,
        project.id(),
        document.documentId(),
        downstreamStepId);

    JsonNode stepOwnedUpstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    JsonNode beforeJoinDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    JsonNode upstreamJoin =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/join-next",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId(),
            UUID.fromString(stepOwnedUpstream.path("step").path("sourceSegmentationId").asText()),
            UUID.fromString(
                stepOwnedUpstream.path("rows").get(1).path("sourceSegmentId").asText()));

    JsonNode joinedUpstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    JsonNode joinedDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(upstreamJoin.path("segmentationId").asText())
        .isEqualTo(joinedUpstream.path("step").path("sourceSegmentationId").asText());
    assertThat(joinedDownstream.path("rows")).hasSize(3);
    assertWorkflowRowSourceAndTargetEqual(
        joinedDownstream.path("rows").get(0), beforeJoinDownstream.path("rows").get(0));
    String joinedSource = joinedDownstream.path("rows").get(1).path("sourceText").asText();
    assertThat(joinedSource)
        .isEqualTo(joinedUpstream.path("rows").get(1).path("targetText").asText());
    assertThat(joinedSource.indexOf("Unless we organize things first"))
        .isEqualTo(joinedSource.lastIndexOf("Unless we organize things first"));
    assertThat(joinedDownstream.path("rows").get(1).path("targetText").asText())
        .contains("Das Budget ist noch nicht freigegeben")
        .contains("Trotzdem sagte der Teamleiter")
        .contains("Unterlagen überall verstreut");
    assertThat(joinedDownstream.path("rows").get(1).path("status").asText()).isEqualTo("DRAFT");
    assertThat(joinedDownstream.path("rows").get(1).path("sourceChanged").asBoolean()).isTrue();
    assertWorkflowRowSourceAndTargetEqual(
        joinedDownstream.path("rows").get(2), beforeJoinDownstream.path("rows").get(4));
    assertNoDuplicateWorkflowSourceWindows(joinedDownstream);
    assertNoGarbledWorkflowSource(joinedDownstream);

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"The client demo is tomorrow..\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(joinedUpstream.path("rows").get(0).path("sourceSegmentId").asText()));

    JsonNode afterRowOneEditJoinedDownstream =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertNoDuplicateWorkflowSourceWindows(afterRowOneEditJoinedDownstream);
    assertNoGarbledWorkflowSource(afterRowOneEditJoinedDownstream);
    assertThat(afterRowOneEditJoinedDownstream.path("rows")).hasSize(3);
    assertThat(afterRowOneEditJoinedDownstream.path("rows").get(0).path("sourceText").asText())
        .isEqualTo("The client demo is tomorrow..");
    assertThat(afterRowOneEditJoinedDownstream.path("rows").get(0).path("targetText").asText())
        .isEqualTo("Die Kundendemo ist morgen.");
    assertThat(afterRowOneEditJoinedDownstream.path("rows").get(0).path("status").asText())
        .isEqualTo("DRAFT");
    assertThat(
            afterRowOneEditJoinedDownstream.path("rows").get(0).path("sourceChanged").asBoolean())
        .isTrue();
    assertWorkflowRowSourceAndTargetEqual(
        afterRowOneEditJoinedDownstream.path("rows").get(1), joinedDownstream.path("rows").get(1));
    assertThat(afterRowOneEditJoinedDownstream.path("rows").get(1).path("status").asText())
        .isEqualTo(joinedDownstream.path("rows").get(1).path("status").asText());
    assertThat(
            afterRowOneEditJoinedDownstream.path("rows").get(1).path("sourceChanged").asBoolean())
        .isEqualTo(joinedDownstream.path("rows").get(1).path("sourceChanged").asBoolean());
    assertWorkflowRowSourceAndTargetEqual(
        afterRowOneEditJoinedDownstream.path("rows").get(2), joinedDownstream.path("rows").get(2));
    assertThat(afterRowOneEditJoinedDownstream.path("rows").get(2).path("status").asText())
        .isEqualTo(joinedDownstream.path("rows").get(2).path("status").asText());
    assertThat(
            afterRowOneEditJoinedDownstream.path("rows").get(2).path("sourceChanged").asBoolean())
        .isEqualTo(joinedDownstream.path("rows").get(2).path("sourceChanged").asBoolean());
  }

  @Test
  void materializedDownstreamPreservesAllRowsWhenUpstreamSegmentSplitsAfterHandoff() {
    ProjectSummary project = createProject("Materialized Downstream Split Rebase Project");
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "proof.docx",
            "en-US",
            List.of(
                "Client demo tomorrow.",
                "Lead said. Budget pending. Materials scattered.",
                "Final warning."));

    JsonNode upstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    assertThat(upstreamStep.path("rows")).hasSize(3);

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Demo client demain.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Le chef a parlé. Le budget est en attente. Les matériaux sont éparpillés.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Avertissement final.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));

    JsonNode upstreamHandoff =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    JsonNode downstreamCreate =
        createTranslationStep(
            project.id(),
            document.documentId(),
            UUID.fromString(upstreamHandoff.path("targetBranchId").asText()),
            "de-DE");
    UUID downstreamStepId = UUID.fromString(downstreamCreate.path("stepId").asText());

    JsonNode downstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(downstreamStep.path("rows")).hasSize(3);

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Kundendemo morgen.\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Der Leiter sprach. Das Budget steht aus. Die Unterlagen sind verstreut.\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Letzte Warnung.\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
        null,
        project.id(),
        document.documentId(),
        downstreamStepId);

    JsonNode initialSegments =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            document.activeSegmentationId());
    JsonNode originalMiddleRow = initialSegments.path("items").get(1);
    String firstSplitTokenId =
        DocumentSourceTokenCodec.tokenize(originalMiddleRow.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("said."))
            .findFirst()
            .orElseThrow()
            .tokenId();

    JsonNode firstSplit =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
            """
            {
              "afterSourceTokenId": "%s",
              "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
            }
            """
                .formatted(firstSplitTokenId),
            project.id(),
            document.documentId(),
            document.activeSegmentationId(),
            UUID.fromString(originalMiddleRow.path("segmentId").asText()));

    UUID firstSplitSegmentationId = UUID.fromString(firstSplit.path("segmentationId").asText());
    JsonNode firstSplitPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            firstSplitSegmentationId);
    JsonNode splitTailRow = firstSplitPage.path("items").get(2);
    String secondSplitTokenId =
        DocumentSourceTokenCodec.tokenize(splitTailRow.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("pending."))
            .findFirst()
            .orElseThrow()
            .tokenId();

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(secondSplitTokenId),
        project.id(),
        document.documentId(),
        firstSplitSegmentationId,
        UUID.fromString(splitTailRow.path("segmentId").asText()));

    JsonNode reboundUpstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    assertThat(reboundUpstreamStep.path("rows")).hasSize(5);

    JsonNode immediatelyRebasedDownstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(immediatelyRebasedDownstreamStep.path("rows")).hasSize(5);
    assertThat(immediatelyRebasedDownstreamStep.path("rows").get(1).path("sourceText").asText())
        .isEqualTo("Le chef a parlé. Le budget est en attente. Les matériaux sont éparpillés.");
    assertThat(immediatelyRebasedDownstreamStep.path("rows").get(2).path("sourceText").asText())
        .isEqualTo("Le chef a parlé. Le budget est en attente. Les matériaux sont éparpillés.");
    assertThat(immediatelyRebasedDownstreamStep.path("rows").get(3).path("sourceText").asText())
        .isEqualTo("Le chef a parlé. Le budget est en attente. Les matériaux sont éparpillés.");
    for (int affectedIndex = 1; affectedIndex <= 3; affectedIndex += 1) {
      assertThat(
              immediatelyRebasedDownstreamStep
                  .path("rows")
                  .get(affectedIndex)
                  .path("targetText")
                  .asText())
          .isEqualTo("Der Leiter sprach. Das Budget steht aus. Die Unterlagen sind verstreut.");
      assertThat(
              immediatelyRebasedDownstreamStep
                  .path("rows")
                  .get(affectedIndex)
                  .path("status")
                  .asText())
          .isEqualTo("DRAFT");
    }
    assertThat(immediatelyRebasedDownstreamStep.path("rows").get(4).path("sourceText").asText())
        .isEqualTo("Avertissement final.");
    assertThat(immediatelyRebasedDownstreamStep.path("rows").get(4).path("targetText").asText())
        .isEqualTo("Letzte Warnung.");
    assertThat(immediatelyRebasedDownstreamStep.path("rows").get(4).path("status").asText())
        .isEqualTo("CONFIRMED");
    assertThat(
            immediatelyRebasedDownstreamStep.path("rows").get(4).path("sourceChanged").asBoolean())
        .isFalse();

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Le chef a parlé.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(reboundUpstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Le budget est en attente.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(reboundUpstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Les matériaux sont éparpillés.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(reboundUpstreamStep.path("rows").get(3).path("sourceSegmentId").asText()));

    JsonNode confirmedUpstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    assertThat(confirmedUpstreamStep.path("rows")).hasSize(5);
    assertThat(confirmedUpstreamStep.path("rows").get(1).path("targetText").asText())
        .isEqualTo("Le chef a parlé.");
    assertThat(confirmedUpstreamStep.path("rows").get(2).path("targetText").asText())
        .isEqualTo("Le budget est en attente.");
    assertThat(confirmedUpstreamStep.path("rows").get(3).path("targetText").asText())
        .isEqualTo("Les matériaux sont éparpillés.");

    JsonNode rebasedDownstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);

    assertThat(rebasedDownstreamStep.path("rows")).hasSize(5);

    assertThat(rebasedDownstreamStep.path("rows").get(0).path("sourceText").asText())
        .isEqualTo("Demo client demain.");
    assertThat(rebasedDownstreamStep.path("rows").get(0).path("targetText").asText())
        .isEqualTo("Kundendemo morgen.");
    assertThat(rebasedDownstreamStep.path("rows").get(0).path("sourceChanged").asBoolean())
        .isFalse();
    assertThat(rebasedDownstreamStep.path("rows").get(0).path("status").asText())
        .isEqualTo("CONFIRMED");

    for (int affectedIndex = 1; affectedIndex <= 3; affectedIndex += 1) {
      assertThat(rebasedDownstreamStep.path("rows").get(affectedIndex).path("targetText").asText())
          .isEqualTo("Der Leiter sprach. Das Budget steht aus. Die Unterlagen sind verstreut.");
      assertThat(rebasedDownstreamStep.path("rows").get(affectedIndex).path("status").asText())
          .isEqualTo("DRAFT");
    }
    assertThat(rebasedDownstreamStep.path("rows").get(1).path("sourceText").asText())
        .isEqualTo("Le chef a parlé.");
    assertThat(rebasedDownstreamStep.path("rows").get(2).path("sourceText").asText())
        .isEqualTo("Le budget est en attente.");
    assertThat(rebasedDownstreamStep.path("rows").get(3).path("sourceText").asText())
        .isEqualTo("Les matériaux sont éparpillés.");

    assertThat(rebasedDownstreamStep.path("rows").get(4).path("sourceText").asText())
        .isEqualTo("Avertissement final.");
    assertThat(rebasedDownstreamStep.path("rows").get(4).path("targetText").asText())
        .isEqualTo("Letzte Warnung.");
    assertThat(rebasedDownstreamStep.path("rows").get(4).path("sourceChanged").asBoolean())
        .isFalse();
    assertThat(rebasedDownstreamStep.path("rows").get(4).path("status").asText())
        .isEqualTo("CONFIRMED");

    UUID firstSplitUpstreamSegmentId =
        UUID.fromString(confirmedUpstreamStep.path("rows").get(1).path("sourceSegmentId").asText());
    for (String cycledTarget : List.of("B", "A", "C", "A", "B", "A")) {
      putJson(
          "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
          "{\"targetText\":\"%s\"}".formatted(cycledTarget),
          project.id(),
          document.documentId(),
          document.initialTranslationStepId(),
          firstSplitUpstreamSegmentId);

      JsonNode cycledDownstreamStep =
          getJson(
              "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
              project.id(),
              document.documentId(),
              downstreamStepId);

      assertThat(cycledDownstreamStep.path("rows")).hasSize(5);
      assertThat(cycledDownstreamStep.path("rows").get(1).path("sourceText").asText())
          .isEqualTo(cycledTarget);
      JsonNode cycledDownstreamSegments =
          getJson(
              "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
              project.id(),
              document.documentId(),
              UUID.fromString(
                  cycledDownstreamStep.path("step").path("sourceSegmentationId").asText()));
      assertThat(cycledDownstreamSegments.path("items")).hasSize(5);
      assertThat(cycledDownstreamSegments.path("items").get(1).path("sourceText").asText())
          .isEqualTo(cycledTarget);
      assertThat(cycledDownstreamStep.path("rows").get(1).path("targetText").asText())
          .isEqualTo("Der Leiter sprach. Das Budget steht aus. Die Unterlagen sind verstreut.");
      assertThat(cycledDownstreamStep.path("rows").get(2).path("sourceText").asText())
          .isEqualTo("Le budget est en attente.");
      assertThat(cycledDownstreamStep.path("rows").get(2).path("targetText").asText())
          .isEqualTo("Der Leiter sprach. Das Budget steht aus. Die Unterlagen sind verstreut.");
      assertThat(cycledDownstreamStep.path("rows").get(3).path("sourceText").asText())
          .isEqualTo("Les matériaux sont éparpillés.");
      assertThat(cycledDownstreamStep.path("rows").get(3).path("targetText").asText())
          .isEqualTo("Der Leiter sprach. Das Budget steht aus. Die Unterlagen sind verstreut.");
      assertThat(cycledDownstreamStep.path("rows").get(4).path("sourceText").asText())
          .isEqualTo("Avertissement final.");
      assertThat(cycledDownstreamStep.path("rows").get(4).path("targetText").asText())
          .isEqualTo("Letzte Warnung.");
      assertThat(cycledDownstreamStep.path("rows").get(4).path("status").asText())
          .isEqualTo("CONFIRMED");
    }
  }

  @Test
  void materializedDownstreamKeepsUnrelatedSameSlotRowsWhenEarlierUpstreamSegmentSplits() {
    ProjectSummary project = createProject("Materialized Downstream Same Slot Split Scope Project");
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "same-slot-split-scope.docx",
            "en-US",
            List.of("Alpha one. Beta two. Gamma three."));

    JsonNode initialPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            document.activeSegmentationId());
    JsonNode originalRow = initialPage.path("items").get(0);
    String firstSplitTokenId =
        DocumentSourceTokenCodec.tokenize(originalRow.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("one."))
            .findFirst()
            .orElseThrow()
            .tokenId();

    JsonNode firstSplit =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
            """
            {
              "afterSourceTokenId": "%s",
              "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
            }
            """
                .formatted(firstSplitTokenId),
            project.id(),
            document.documentId(),
            document.activeSegmentationId(),
            UUID.fromString(originalRow.path("segmentId").asText()));

    UUID firstSplitSegmentationId = UUID.fromString(firstSplit.path("segmentationId").asText());
    JsonNode firstSplitPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            firstSplitSegmentationId);
    JsonNode tailRow = firstSplitPage.path("items").get(1);
    String secondSplitTokenId =
        DocumentSourceTokenCodec.tokenize(tailRow.path("sourceText").asText()).stream()
            .filter(token -> token.value().contains("two."))
            .findFirst()
            .orElseThrow()
            .tokenId();

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(secondSplitTokenId),
        project.id(),
        document.documentId(),
        firstSplitSegmentationId,
        UUID.fromString(tailRow.path("segmentId").asText()));

    JsonNode upstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    assertThat(upstreamStep.path("rows")).hasSize(3);

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"A\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"B\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"C\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));

    JsonNode upstreamHandoff =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    JsonNode downstreamCreate =
        createTranslationStep(
            project.id(),
            document.documentId(),
            UUID.fromString(upstreamHandoff.path("targetBranchId").asText()),
            "de-DE");
    UUID downstreamStepId = UUID.fromString(downstreamCreate.path("stepId").asText());
    JsonNode downstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(downstreamStep.path("rows")).hasSize(3);

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"X\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Y\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Z\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));
    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
        null,
        project.id(),
        document.documentId(),
        downstreamStepId);

    JsonNode currentSourcePage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            UUID.fromString(
                getJson(
                        "/api/projects/{projectId}/documents/{documentId}/editor",
                        project.id(),
                        document.documentId())
                    .path("activeSegmentation")
                    .path("segmentationId")
                    .asText()));
    String splitFirstAgainTokenId =
        DocumentSourceTokenCodec.tokenize(
                currentSourcePage.path("items").get(0).path("sourceText").asText())
            .stream()
            .filter(token -> token.value().equals("Alpha"))
            .findFirst()
            .orElseThrow()
            .tokenId();

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(splitFirstAgainTokenId),
        project.id(),
        document.documentId(),
        UUID.fromString(currentSourcePage.path("items").get(0).path("segmentationId").asText()),
        UUID.fromString(currentSourcePage.path("items").get(0).path("segmentId").asText()));

    JsonNode rebasedDownstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(rebasedDownstreamStep.path("rows")).hasSize(4);
    assertThat(rebasedDownstreamStep.path("rows").get(0).path("targetText").asText())
        .isEqualTo("X");
    assertThat(rebasedDownstreamStep.path("rows").get(1).path("targetText").asText())
        .isEqualTo("X");
    assertThat(rebasedDownstreamStep.path("rows").get(2).path("sourceText").asText())
        .isEqualTo("B");
    assertThat(rebasedDownstreamStep.path("rows").get(2).path("targetText").asText())
        .isEqualTo("Y");
    assertThat(rebasedDownstreamStep.path("rows").get(2).path("status").asText())
        .isEqualTo("CONFIRMED");
    assertThat(rebasedDownstreamStep.path("rows").get(3).path("sourceText").asText())
        .isEqualTo("C");
    assertThat(rebasedDownstreamStep.path("rows").get(3).path("targetText").asText())
        .isEqualTo("Z");
    assertThat(rebasedDownstreamStep.path("rows").get(3).path("status").asText())
        .isEqualTo("CONFIRMED");
  }

  @Test
  void materializedDownstreamTracksCurrentUpstreamSourceWhenTranslationCyclesBackToEarlierValue() {
    ProjectSummary project = createProject("Materialized Downstream Translation Cycle Project");
    DocumentImportSummary document =
        importDocument(
            project.id(), "translation-cycle.docx", "en-US", List.of("Cycle row.", "Stable row."));

    JsonNode upstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"A\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Stable\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));

    JsonNode upstreamHandoff =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    JsonNode downstreamCreate =
        createTranslationStep(
            project.id(),
            document.documentId(),
            UUID.fromString(upstreamHandoff.path("targetBranchId").asText()),
            "de-DE");
    UUID downstreamStepId = UUID.fromString(downstreamCreate.path("stepId").asText());

    JsonNode downstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"X\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Y\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(downstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
        null,
        project.id(),
        document.documentId(),
        downstreamStepId);

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"B\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));

    JsonNode downstreamAfterB =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(downstreamAfterB.path("rows").get(0).path("sourceText").asText()).isEqualTo("B");
    assertThat(downstreamAfterB.path("rows").get(0).path("targetText").asText()).isEqualTo("X");
    assertThat(downstreamAfterB.path("rows").get(0).path("sourceChanged").asBoolean()).isTrue();
    assertThat(downstreamAfterB.path("rows").get(0).path("status").asText()).isEqualTo("DRAFT");

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"A\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));

    JsonNode downstreamAfterA =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(downstreamAfterA.path("rows").get(0).path("sourceText").asText()).isEqualTo("A");
    assertThat(downstreamAfterA.path("rows").get(0).path("targetText").asText()).isEqualTo("X");
    assertThat(downstreamAfterA.path("rows").get(0).path("sourceChanged").asBoolean()).isTrue();
    assertThat(downstreamAfterA.path("rows").get(0).path("status").asText()).isEqualTo("DRAFT");

    assertThat(downstreamAfterA.path("rows").get(1).path("sourceText").asText())
        .isEqualTo("Stable");
    assertThat(downstreamAfterA.path("rows").get(1).path("targetText").asText()).isEqualTo("Y");
    assertThat(downstreamAfterA.path("rows").get(1).path("sourceChanged").asBoolean()).isFalse();
    assertThat(downstreamAfterA.path("rows").get(1).path("status").asText()).isEqualTo("CONFIRMED");

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"C\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    JsonNode downstreamAfterC =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(downstreamAfterC.path("rows").get(0).path("sourceText").asText()).isEqualTo("C");
    assertThat(downstreamAfterC.path("rows").get(0).path("targetText").asText()).isEqualTo("X");

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"A\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    JsonNode downstreamAfterSecondA =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(downstreamAfterSecondA.path("rows").get(0).path("sourceText").asText())
        .isEqualTo("A");
    assertThat(downstreamAfterSecondA.path("rows").get(0).path("targetText").asText())
        .isEqualTo("X");

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"B\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    JsonNode downstreamAfterSecondB =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(downstreamAfterSecondB.path("rows").get(0).path("sourceText").asText())
        .isEqualTo("B");
    assertThat(downstreamAfterSecondB.path("rows").get(0).path("targetText").asText())
        .isEqualTo("X");

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"A\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    JsonNode downstreamAfterFinalA =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(downstreamAfterFinalA.path("rows").get(0).path("sourceText").asText())
        .isEqualTo("A");
    assertThat(downstreamAfterFinalA.path("rows").get(0).path("targetText").asText())
        .isEqualTo("X");
    assertThat(downstreamAfterFinalA.path("rows").get(1).path("sourceText").asText())
        .isEqualTo("Stable");
    assertThat(downstreamAfterFinalA.path("rows").get(1).path("targetText").asText())
        .isEqualTo("Y");
    assertThat(downstreamAfterFinalA.path("rows").get(1).path("status").asText())
        .isEqualTo("CONFIRMED");
  }

  @Test
  void
      stepOwnedMaterializedDownstreamCollapsesLocalChildrenWhenUpstreamJoinSpansTheirParentInterval() {
    ProjectSummary project = createProject("Step Owned Materialized Join Collapse Project");
    DocumentImportSummary document =
        importDocument(project.id(), "join-collapse.docx", "en-US", List.of("Alpha Beta Gamma"));

    JsonNode initialPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            document.activeSegmentationId());
    JsonNode originalRow = initialPage.path("items").get(0);
    String upstreamSplitTokenId =
        DocumentSourceTokenCodec.tokenize(originalRow.path("sourceText").asText()).stream()
            .filter(token -> token.value().equals("Alpha"))
            .findFirst()
            .orElseThrow()
            .tokenId();

    JsonNode upstreamSplit =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
            """
            {
              "afterSourceTokenId": "%s",
              "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
            }
            """
                .formatted(upstreamSplitTokenId),
            project.id(),
            document.documentId(),
            document.activeSegmentationId(),
            UUID.fromString(originalRow.path("segmentId").asText()));
    UUID splitSegmentationId = UUID.fromString(upstreamSplit.path("segmentationId").asText());

    JsonNode upstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    assertThat(upstreamStep.path("rows")).hasSize(2);

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Charlie\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Delta Echo\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        UUID.fromString(upstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));

    JsonNode upstreamHandoff =
        postJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            null,
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    JsonNode downstreamCreate =
        createTranslationStep(
            project.id(),
            document.documentId(),
            UUID.fromString(upstreamHandoff.path("targetBranchId").asText()),
            "de-DE");
    UUID downstreamStepId = UUID.fromString(downstreamCreate.path("stepId").asText());

    JsonNode downstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    UUID downstreamSegmentationId =
        UUID.fromString(downstreamStep.path("step").path("sourceSegmentationId").asText());
    assertThat(downstreamStep.path("rows")).hasSize(2);

    String splitTokenId =
        DocumentSourceTokenCodec.tokenize(
                downstreamStep.path("rows").get(1).path("sourceText").asText())
            .stream()
            .filter(token -> token.value().equals("Delta"))
            .findFirst()
            .orElseThrow()
            .tokenId();

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split",
        """
        {
          "afterSourceTokenId": "%s",
          "coordinateSpace": "UNICODE_CODE_POINT_END_EXCLUSIVE"
        }
        """
            .formatted(splitTokenId),
        project.id(),
        document.documentId(),
        downstreamStepId,
        downstreamSegmentationId,
        UUID.fromString(downstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    assertThat(stepSourceSegmentationMode(downstreamStepId)).isEqualTo("STEP_OWNED");

    JsonNode splitDownstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);
    assertThat(splitDownstreamStep.path("rows")).hasSize(3);
    assertThat(splitDownstreamStep.path("rows").get(0).path("sourceText").asText())
        .isEqualTo("Charlie");
    assertThat(splitDownstreamStep.path("rows").get(1).path("sourceText").asText())
        .isEqualTo("Delta");
    assertThat(splitDownstreamStep.path("rows").get(2).path("sourceText").asText())
        .isEqualTo("Echo");

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Karl\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(splitDownstreamStep.path("rows").get(0).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Delta-de\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(splitDownstreamStep.path("rows").get(1).path("sourceSegmentId").asText()));
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Echo-de\"}",
        project.id(),
        document.documentId(),
        downstreamStepId,
        UUID.fromString(splitDownstreamStep.path("rows").get(2).path("sourceSegmentId").asText()));

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
        null,
        project.id(),
        document.documentId(),
        downstreamStepId);

    UUID firstUpstreamRowId =
        UUID.fromString(upstreamStep.path("rows").get(0).path("sourceSegmentId").asText());
    for (String cycledTarget : List.of("Bravo", "Charlie", "Zulu", "Charlie", "Bravo", "Charlie")) {
      putJson(
          "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
          "{\"targetText\":\"%s\"}".formatted(cycledTarget),
          project.id(),
          document.documentId(),
          document.initialTranslationStepId(),
          firstUpstreamRowId);
      JsonNode cycledDownstreamStep =
          getJson(
              "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
              project.id(),
              document.documentId(),
              downstreamStepId);
      assertThat(cycledDownstreamStep.path("rows")).hasSize(3);
      assertThat(cycledDownstreamStep.path("rows").get(0).path("sourceText").asText())
          .isEqualTo(cycledTarget);
      assertThat(cycledDownstreamStep.path("rows").get(0).path("targetText").asText())
          .isEqualTo("Karl");
      assertThat(cycledDownstreamStep.path("rows").get(1).path("sourceText").asText())
          .isEqualTo("Delta");
      assertThat(cycledDownstreamStep.path("rows").get(1).path("targetText").asText())
          .isEqualTo("Delta-de");
      assertThat(cycledDownstreamStep.path("rows").get(1).path("status").asText())
          .isEqualTo("CONFIRMED");
      assertThat(cycledDownstreamStep.path("rows").get(2).path("sourceText").asText())
          .isEqualTo("Echo");
      assertThat(cycledDownstreamStep.path("rows").get(2).path("targetText").asText())
          .isEqualTo("Echo-de");
      assertThat(cycledDownstreamStep.path("rows").get(2).path("status").asText())
          .isEqualTo("CONFIRMED");
      JsonNode cycledDownstreamSegments =
          getJson(
              "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
              project.id(),
              document.documentId(),
              UUID.fromString(
                  cycledDownstreamStep.path("step").path("sourceSegmentationId").asText()));
      assertThat(cycledDownstreamSegments.path("items")).hasSize(3);
      assertThat(cycledDownstreamSegments.path("items").get(0).path("sourceText").asText())
          .isEqualTo(cycledTarget);
    }

    JsonNode upstreamSegments =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            splitSegmentationId);
    UUID leftSegmentId =
        UUID.fromString(upstreamSegments.path("items").get(0).path("segmentId").asText());

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/join-next",
        null,
        project.id(),
        document.documentId(),
        splitSegmentationId,
        leftSegmentId);

    JsonNode rebasedDownstreamStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            downstreamStepId);

    assertThat(rebasedDownstreamStep.path("rows")).hasSize(1);
    assertThat(rebasedDownstreamStep.path("rows").get(0).path("sourceText").asText())
        .isEqualTo("Charlie Delta Echo");
    assertThat(rebasedDownstreamStep.path("rows").get(0).path("targetText").asText())
        .isEqualTo("Karl Delta-de Echo-de");
    assertThat(rebasedDownstreamStep.path("rows").get(0).path("status").asText())
        .isEqualTo("DRAFT");
    JsonNode rebasedDownstreamSegments =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            UUID.fromString(
                rebasedDownstreamStep.path("step").path("sourceSegmentationId").asText()));
    assertThat(rebasedDownstreamSegments.path("items")).hasSize(1);
    assertThat(rebasedDownstreamSegments.path("items").get(0).path("sourceText").asText())
        .isEqualTo("Charlie Delta Echo");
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
  void splitCarriesForwardExistingTargetTranslationToBothChildRows() {
    ProjectSummary project = createProject("Split Carry Forward Project");
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "split-carry-forward.docx",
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

    JsonNode initialStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    UUID originalSegmentId =
        UUID.fromString(initialStep.path("rows").get(0).path("sourceSegmentId").asText());
    String carriedTargetText = "Budget approved. Timeline moved yesterday.";

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"%s\"}".formatted(carriedTargetText),
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        originalSegmentId);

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

    JsonNode splitStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    assertThat(splitStep.path("rows")).hasSize(2);
    assertThat(splitStep.path("rows").get(0).path("targetText").asText())
        .isEqualTo(carriedTargetText);
    assertThat(splitStep.path("rows").get(1).path("targetText").asText())
        .isEqualTo(carriedTargetText);
    assertThat(splitStep.path("rows").get(0).path("status").asText()).isEqualTo("DRAFT");
    assertThat(splitStep.path("rows").get(1).path("status").asText()).isEqualTo("DRAFT");
  }

  @Test
  void joinCarriesForwardMergedTargetTranslationFromBothChildRows() {
    ProjectSummary project = createProject("Join Carry Forward Project");
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "join-carry-forward.docx",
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

    JsonNode splitStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    UUID firstSplitRowId =
        UUID.fromString(splitStep.path("rows").get(0).path("sourceSegmentId").asText());
    UUID secondSplitRowId =
        UUID.fromString(splitStep.path("rows").get(1).path("sourceSegmentId").asText());

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Budget approved. \"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        firstSplitRowId);
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Timeline moved yesterday.\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        secondSplitRowId);

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/join-next",
        null,
        project.id(),
        document.documentId(),
        splitSegmentationId,
        leftSegmentId);

    JsonNode joinedStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());

    assertThat(joinedStep.path("rows")).hasSize(1);
    assertThat(joinedStep.path("rows").get(0).path("targetText").asText())
        .isEqualTo("Budget approved. Timeline moved yesterday.");
    assertThat(joinedStep.path("rows").get(0).path("status").asText()).isEqualTo("DRAFT");
  }

  @Test
  void splitConsumesBoundaryWhitespaceAndJoinRestoresItInSourceAndTarget() {
    ProjectSummary project = createProject("Whitespace Boundary Project");
    DocumentImportSummary document =
        importDocument(project.id(), "whitespace-boundary.docx", "en-US", List.of("Alpha Beta"));

    JsonNode initialPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            document.activeSegmentationId());
    JsonNode originalRow = initialPage.path("items").get(0);
    String splitTokenId =
        DocumentSourceTokenCodec.tokenize(originalRow.path("sourceText").asText()).stream()
            .filter(token -> token.value().equals("Alpha"))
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

    JsonNode splitPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            splitSegmentationId);
    assertThat(splitPage.path("items").get(0).path("sourceText").asText()).isEqualTo("Alpha");
    assertThat(splitPage.path("items").get(1).path("sourceText").asText()).isEqualTo("Beta");
    assertThat(splitPage.path("items").get(0).path("joinAllowedWithNext").asBoolean()).isTrue();

    JsonNode splitStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    UUID leftRowId =
        UUID.fromString(splitStep.path("rows").get(0).path("sourceSegmentId").asText());
    UUID rightRowId =
        UUID.fromString(splitStep.path("rows").get(1).path("sourceSegmentId").asText());

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Bonjour\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        leftRowId);
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Monde\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        rightRowId);

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/join-next",
        null,
        project.id(),
        document.documentId(),
        splitSegmentationId,
        leftSegmentId);

    JsonNode joinedPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            getJson(
                    "/api/projects/{projectId}/documents/{documentId}/editor",
                    project.id(),
                    document.documentId())
                .path("activeSegmentation")
                .path("segmentationId")
                .asText());
    assertThat(joinedPage.path("items").get(0).path("sourceText").asText()).isEqualTo("Alpha Beta");

    JsonNode joinedStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    assertThat(joinedStep.path("rows")).hasSize(1);
    assertThat(joinedStep.path("rows").get(0).path("targetText").asText())
        .isEqualTo("Bonjour Monde");
  }

  @Test
  void splitConsumesExplicitLinebreakAndJoinRestoresItInSourceAndTarget() {
    ProjectSummary project = createProject("Linebreak Boundary Project");
    String linebreak = "<ph:linebreak;_id=1;_class=explicit-event/>";
    DocumentImportSummary document =
        importDocument(
            project.id(),
            "linebreak-boundary.docx",
            "en-US",
            List.of("Alpha" + linebreak + "Beta"));

    JsonNode initialPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            document.activeSegmentationId());
    JsonNode originalRow = initialPage.path("items").get(0);
    String splitTokenId =
        DocumentSourceTokenCodec.tokenize(originalRow.path("sourceText").asText()).stream()
            .filter(
                token ->
                    DocumentSourceTokenCodec.isExplicitLinebreakPlaceholderToken(token.value()))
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

    JsonNode splitPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            splitSegmentationId);
    assertThat(splitPage.path("items").get(0).path("sourceText").asText()).isEqualTo("Alpha");
    assertThat(splitPage.path("items").get(1).path("sourceText").asText()).isEqualTo("Beta");
    assertThat(splitPage.path("items").get(0).path("joinAllowedWithNext").asBoolean()).isTrue();

    JsonNode splitStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    UUID leftRowId =
        UUID.fromString(splitStep.path("rows").get(0).path("sourceSegmentId").asText());
    UUID rightRowId =
        UUID.fromString(splitStep.path("rows").get(1).path("sourceSegmentId").asText());
    assertThat(splitStep.path("rows").get(0).path("sourceText").asText()).isEqualTo("Alpha");
    assertThat(splitStep.path("rows").get(1).path("sourceText").asText()).isEqualTo("Beta");

    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Bonjour\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        leftRowId);
    putJson(
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
        "{\"targetText\":\"Monde\"}",
        project.id(),
        document.documentId(),
        document.initialTranslationStepId(),
        rightRowId);

    postJson(
        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/join-next",
        null,
        project.id(),
        document.documentId(),
        splitSegmentationId,
        leftSegmentId);

    JsonNode joinedBootstrap =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/editor",
            project.id(),
            document.documentId());
    JsonNode joinedPage =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments",
            project.id(),
            document.documentId(),
            joinedBootstrap.path("activeSegmentation").path("segmentationId").asText());
    assertThat(joinedPage.path("items").get(0).path("sourceText").asText())
        .isEqualTo("Alpha" + linebreak + "Beta");

    JsonNode joinedStep =
        getJson(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
            project.id(),
            document.documentId(),
            document.initialTranslationStepId());
    assertThat(joinedStep.path("rows")).hasSize(1);
    assertThat(joinedStep.path("rows").get(0).path("targetText").asText())
        .isEqualTo("Bonjour" + linebreak + "Monde");
  }

  @Test
  void splittingCopiesSegmentMetadataToBothHalves() {
    ProjectSummary project = createProject("Split Metadata Project");
    DocumentImportSummary document =
        importDocument(
            project.id(), "split-metadata.docx", "en-US", List.of("The cat sat down. It rained."));
    String segments =
        "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments";
    UUID segmentId =
        UUID.fromString(
            getJson(segments, project.id(), document.documentId(), document.activeSegmentationId())
                .path("items")
                .get(0)
                .path("segmentId")
                .asText());
    var unused =
        putJson(
            segments + "/{segmentId}/annotation",
            """
            { "speaker": "Narrator" }
            """,
            project.id(),
            document.documentId(),
            document.activeSegmentationId(),
            segmentId);

    JsonNode split =
        postJson(
            segments + "/{segmentId}/split",
            """
            { "afterSourceTokenId": "tok:12:17" }
            """,
            project.id(),
            document.documentId(),
            document.activeSegmentationId(),
            segmentId);

    for (String side : List.of("leftSegmentId", "rightSegmentId")) {
      JsonNode annotation =
          getJson(
              segments + "/{segmentId}/annotation",
              project.id(),
              document.documentId(),
              UUID.fromString(split.path("segmentationId").asText()),
              UUID.fromString(split.path(side).asText()));
      assertThat(annotation.path("speaker").asText()).isEqualTo("Narrator");
    }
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

  private String jsonTarget(String targetText) {
    try {
      return jsonMapper.writeValueAsString(java.util.Map.of("targetText", targetText));
    } catch (Exception e) {
      throw new IllegalStateException("Failed to serialize target text", e);
    }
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

  private JsonNode patchJson(String pathTemplate, String body, Object... uriVariables) {
    return parseJson(
        Objects.requireNonNull(
            webTestClient
                .patch()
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

  private JsonNode createTranslationStep(
      UUID projectId, UUID documentId, UUID sourceBranchId, String targetLang) {
    return parseJson(
        Objects.requireNonNull(
            webTestClient
                .post()
                .uri(
                    "/api/projects/{projectId}/documents/{documentId}/translation-steps",
                    projectId,
                    documentId)
                .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(
                    """
                    {
                      "sourceBranchId": "%s",
                      "targetLang": "%s"
                    }
                    """
                        .formatted(sourceBranchId, targetLang))
                .exchange()
                .expectStatus()
                .isCreated()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody()));
  }

  private String stepSourceSegmentationMode(UUID stepId) {
    return Objects.requireNonNull(
        jdbcTemplate.queryForObject(
            "SELECT source_segmentation_mode FROM translation_steps WHERE id = ?",
            String.class,
            stepId));
  }

  private JsonNode findWorkflowRoot(JsonNode documentList, String sourceLang, String targetLang) {
    for (JsonNode item : documentList.path("items")) {
      for (JsonNode workflowRoot : item.path("workflowRoots")) {
        if (sourceLang.equals(workflowRoot.path("sourceLang").asText())
            && targetLang.equals(workflowRoot.path("targetLang").asText())) {
          return workflowRoot;
        }
      }
    }
    throw new IllegalStateException(
        "Missing workflow root " + sourceLang + " > " + targetLang + " in document list");
  }

  private void assertWorkflowRowSourceAndTargetEqual(JsonNode actual, JsonNode expected) {
    assertThat(actual.path("stringId").asText()).isEqualTo(expected.path("stringId").asText());
    assertThat(actual.path("sourceText").asText()).isEqualTo(expected.path("sourceText").asText());
    assertThat(actual.path("targetText").asText()).isEqualTo(expected.path("targetText").asText());
  }

  private void assertNoGarbledWorkflowSource(JsonNode stepDetail) {
    for (JsonNode row : stepDetail.path("rows")) {
      assertThat(row.path("sourceText").asText())
          .doesNotContain("UnlUnl")
          .doesNotContain("UnlUnlUnl")
          .doesNotContain("Even so, the team lead said, “Let’s add more features.”Even so");
    }
  }

  private void assertNoDuplicateWorkflowSourceWindows(JsonNode stepDetail) {
    java.util.Set<String> windows = new java.util.LinkedHashSet<>();
    for (JsonNode row : stepDetail.path("rows")) {
      String window = row.path("stringId").asText() + "\u0000" + row.path("sourceText").asText();
      assertThat(windows.add(window)).isTrue();
    }
  }

  private JsonNode parseJson(String body) {
    try {
      return jsonMapper.readTree(body);
    } catch (Exception ex) {
      throw new IllegalStateException("Failed to parse JSON body", ex);
    }
  }
}
