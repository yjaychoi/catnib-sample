package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.contracts.documentio.DeleteSourcePackageRequest;
import com.catnib.poc.contracts.documentio.GenerateExportArtifactRequest;
import com.catnib.poc.contracts.documentio.GenerateExportArtifactResponse;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyRequest;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyResponse;
import com.catnib.poc.contracts.documentio.ImportSourcePackageRequest;
import com.catnib.poc.contracts.documentio.ImportSourcePackageResponse;
import com.catnib.poc.contracts.documentio.PackagePartSummary;
import com.catnib.poc.contracts.documentio.ReinsertionSlotSummary;
import com.catnib.poc.editor.domain.document.DocumentSourceTokenCodec;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.dto.documentimport.DocumentImportSummary;
import com.catnib.poc.editor.dto.documentsegment.ResegmentDocumentSummary;
import com.catnib.poc.editor.dto.documentsegment.SplitDocumentSegmentSummary;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import com.catnib.poc.editor.dto.translationstep.TranslationStepDetail;
import com.catnib.poc.editor.dto.translationstep.TranslationStepExportSummary;
import com.catnib.poc.editor.dto.translationstep.TranslationStepHandoffSummary;
import com.catnib.poc.editor.dto.translationstep.TranslationStepRowSummary;
import com.catnib.poc.editor.usecase.authz.EditorRoleBindingStore;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.authz.RoleBindingQuery;
import com.catnib.poc.platform.jdbc.RowValueExtractor;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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

@BaseSpringBootNoKafkaTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
@DisplayName("Document import integration")
class DocumentImportIntegrationTest extends AbstractEditorPostgresTest {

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
  @Autowired private EditorRoleBindingStore roleBindingStore;
  @Autowired private DataSource dataSource;

  @MockitoBean
  private Function<ImportSourcePackageRequest, ImportSourcePackageResponse> importSourcePackage;

  @MockitoBean
  private Function<GetSourcePackageTopologyRequest, GetSourcePackageTopologyResponse>
      getSourcePackageTopology;

  @MockitoBean private Function<DeleteSourcePackageRequest, ?> deleteSourcePackage;

  @MockitoBean
  private Function<GenerateExportArtifactRequest, GenerateExportArtifactResponse>
      generateExportArtifact;

  private WebTestClient webTestClient;
  private JdbcTemplate jdbcTemplate;

  @BeforeEach
  void setUp() {
    this.webTestClient =
        WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + port)
            .responseTimeout(Duration.ofSeconds(30))
            .build();
    this.jdbcTemplate = new JdbcTemplate(dataSource);

    jdbcTemplate.update("DELETE FROM step_materialized_slots");
    jdbcTemplate.update("DELETE FROM step_translation_slices");
    jdbcTemplate.update("DELETE FROM step_translations");
    jdbcTemplate.update("DELETE FROM translation_steps");
    jdbcTemplate.update("DELETE FROM segments");
    jdbcTemplate.update("DELETE FROM segmentation_versions");
    jdbcTemplate.update("DELETE FROM branch_slot_content");
    jdbcTemplate.update("DELETE FROM text_branches");
    jdbcTemplate.update("DELETE FROM documents");
    projectRepository.deleteAll();
  }

  @Test
  void importCreatesDocumentAndBootstrapRows() {
    UUID sourcePackageId = UUID.randomUUID();
    ProjectSummary project = createProject("Imported Project");
    when(importSourcePackage.apply(any()))
        .thenReturn(
            ImportSourcePackageResponse.newBuilder()
                .setSourcePackageId(sourcePackageId.toString())
                .setFormatKind("docx")
                .setSkeletonChecksum("abc123")
                .build());
    when(getSourcePackageTopology.apply(any()))
        .thenReturn(
            GetSourcePackageTopologyResponse.newBuilder()
                .setSourcePackageId(sourcePackageId.toString())
                .setSourceLang("ko-KR")
                .setFormatKind("docx")
                .addPackageParts(
                    PackagePartSummary.newBuilder()
                        .setPackagePartId(UUID.randomUUID().toString())
                        .setName("word/document.xml")
                        .setOrdinal(1)
                        .setReinsertionSlotCount(2)
                        .addReinsertionSlots(slotSummary(1, "첫 번째 문장입니다."))
                        .addReinsertionSlots(slotSummary(2, "두 번째 문장입니다."))
                        .build())
                .build());

    DocumentImportSummary body =
        Objects.requireNonNull(
            webTestClient
                .post()
                .uri("/api/projects/{projectId}/document-imports", project.id())
                .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(
                    """
                    {
                      "blobPath": "incoming/proof.docx",
                      "documentName": "proof.docx",
                      "sourceLang": "ko-KR",
                      "targetLang": "en-US"
                    }
                    """)
                .exchange()
                .expectStatus()
                .isCreated()
                .expectBody(DocumentImportSummary.class)
                .returnResult()
                .getResponseBody());

    assertThat(body.sourcePackageId()).isEqualTo(sourcePackageId);
    assertThat(body.sourceLang()).isEqualTo("ko-KR");
    assertThat(body.formatKind()).isEqualTo("docx");

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM documents WHERE id = ?", Integer.class, body.documentId()))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM text_branches WHERE id = ?",
                Integer.class,
                body.sourceBranchId()))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM branch_slot_content WHERE branch_id = ?",
                Integer.class,
                body.sourceBranchId()))
        .isEqualTo(2);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM segmentation_versions WHERE id = ?",
                Integer.class,
                body.activeSegmentationId()))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM segments WHERE segmentation_id = ?",
                Integer.class,
                body.activeSegmentationId()))
        .isEqualTo(2);

    Optional<?> binding =
        roleBindingStore.find(
            new RoleBindingQuery(
                UUID.fromString(TENANT_ID),
                ResourceType.DOCUMENT,
                body.documentId(),
                UUID.fromString(OWNER_USER_ID)));
    assertThat(binding).isPresent();
    verify(deleteSourcePackage, never()).apply(any());

    String persistedSourceLang =
        jdbcTemplate.queryForObject(
            "SELECT source_lang FROM documents WHERE id = ?", String.class, body.documentId());
    assertThat(persistedSourceLang).isEqualTo("ko-KR");

    String persistedFormatKind =
        jdbcTemplate.queryForObject(
            "SELECT format_kind FROM documents WHERE id = ?", String.class, body.documentId());
    assertThat(persistedFormatKind).isEqualTo("docx");

    UUID persistedSourcePackageId =
        RowValueExtractor.requireUuid(
            jdbcTemplate
                .queryForList(
                    "SELECT source_package_id FROM documents WHERE id = ?", body.documentId())
                .getFirst(),
            "source_package_id");
    assertThat(persistedSourcePackageId).isEqualTo(sourcePackageId);
    assertThat(body.initialTranslationStepId()).isNotNull();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM translation_steps WHERE id = ?",
                Integer.class,
                body.initialTranslationStepId()))
        .isEqualTo(1);
  }

  @Test
  void importedDocumentSupportsConfirmHandoffAndExportKickoff() {
    UUID sourcePackageId = UUID.randomUUID();
    UUID exportArtifactId = UUID.randomUUID();
    ProjectSummary project = createProject("Workflow Project");
    when(importSourcePackage.apply(any()))
        .thenReturn(
            ImportSourcePackageResponse.newBuilder()
                .setSourcePackageId(sourcePackageId.toString())
                .setFormatKind("docx")
                .setSkeletonChecksum("abc123")
                .build());
    when(getSourcePackageTopology.apply(any()))
        .thenReturn(
            GetSourcePackageTopologyResponse.newBuilder()
                .setSourcePackageId(sourcePackageId.toString())
                .setSourceLang("ko-KR")
                .setFormatKind("docx")
                .addPackageParts(
                    PackagePartSummary.newBuilder()
                        .setPackagePartId(UUID.randomUUID().toString())
                        .setName("word/document.xml")
                        .setOrdinal(1)
                        .setReinsertionSlotCount(2)
                        .addReinsertionSlots(slotSummary(1, "첫 번째 문장입니다."))
                        .addReinsertionSlots(slotSummary(2, "두 번째 문장입니다."))
                        .build())
                .build());
    when(generateExportArtifact.apply(any()))
        .thenReturn(
            GenerateExportArtifactResponse.newBuilder()
                .setExportArtifactId(exportArtifactId.toString())
                .setBlobKey("tenants/x/source-packages/y/exports/z/proof-en-US.docx")
                .setArtifactChecksum("checksum-1")
                .setArtifactSizeBytes(128)
                .setFileName("proof-en-US.docx")
                .build());

    DocumentImportSummary importSummary =
        Objects.requireNonNull(
            webTestClient
                .post()
                .uri("/api/projects/{projectId}/document-imports", project.id())
                .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(
                    """
                    {
                      "blobPath": "incoming/proof.docx",
                      "documentName": "proof.docx",
                      "sourceLang": "ko-KR",
                      "targetLang": "en-US"
                    }
                    """)
                .exchange()
                .expectStatus()
                .isCreated()
                .expectBody(DocumentImportSummary.class)
                .returnResult()
                .getResponseBody());

    TranslationStepDetail initialStep =
        Objects.requireNonNull(
            webTestClient
                .get()
                .uri(
                    "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
                    project.id(),
                    importSummary.documentId(),
                    importSummary.initialTranslationStepId())
                .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(TranslationStepDetail.class)
                .returnResult()
                .getResponseBody());
    assertThat(initialStep.rows()).hasSize(2);
    assertThat(initialStep.rows()).allMatch(row -> "NOT_STARTED".equals(row.status()));

    webTestClient
        .patch()
        .uri(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
            project.id(),
            importSummary.documentId(),
            importSummary.initialTranslationStepId(),
            initialStep.rows().get(0).sourceSegmentId())
        .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{\"targetText\":\"The first sentence draft.\"}")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.status")
        .isEqualTo("DRAFT");

    webTestClient
        .put()
        .uri(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
            project.id(),
            importSummary.documentId(),
            importSummary.initialTranslationStepId(),
            initialStep.rows().get(0).sourceSegmentId())
        .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{\"targetText\":\"The first sentence.\"}")
        .exchange()
        .expectStatus()
        .isOk();

    webTestClient
        .put()
        .uri(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
            project.id(),
            importSummary.documentId(),
            importSummary.initialTranslationStepId(),
            initialStep.rows().get(1).sourceSegmentId())
        .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{\"targetText\":\"The second sentence.\"}")
        .exchange()
        .expectStatus()
        .isOk();

    TranslationStepHandoffSummary handoffSummary =
        Objects.requireNonNull(
            webTestClient
                .post()
                .uri(
                    "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
                    project.id(),
                    importSummary.documentId(),
                    importSummary.initialTranslationStepId())
                .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(TranslationStepHandoffSummary.class)
                .returnResult()
                .getResponseBody());
    assertThat(handoffSummary.status()).isEqualTo("MATERIALIZED");

    TranslationStepExportSummary exportSummary =
        Objects.requireNonNull(
            webTestClient
                .post()
                .uri(
                    "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/exports",
                    project.id(),
                    importSummary.documentId(),
                    importSummary.initialTranslationStepId())
                .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"fileName\":\"proof-en-US.docx\"}")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(TranslationStepExportSummary.class)
                .returnResult()
                .getResponseBody());

    assertThat(exportSummary.exportArtifactId()).isEqualTo(exportArtifactId);
    assertThat(exportSummary.fileName()).isEqualTo("proof-en-US.docx");
    verify(generateExportArtifact).apply(any(GenerateExportArtifactRequest.class));
  }

  @Test
  void splitAndResegmentPreserveUnchangedConfirmedRowsWhenRefreshingStepDetail() {
    ProjectSummary project = createProject("Step Recovery Project");
    DocumentImportSummary importSummary =
        importDocument(
            project.id(),
            "incoming/step-recovery.docx",
            "step-recovery.docx",
            "ko-KR",
            "en-US",
            List.of("첫 번째 문장입니다. 이어지는 절이 있습니다.", "두 번째 문장입니다."));

    TranslationStepDetail initialStep =
        getTranslationStep(
            project.id(), importSummary.documentId(), importSummary.initialTranslationStepId());
    TranslationStepRowSummary firstRow = rowByStringId(initialStep, "slot-1");
    TranslationStepRowSummary secondRow = rowByStringId(initialStep, "slot-2");

    confirmRow(
        project.id(),
        importSummary.documentId(),
        importSummary.initialTranslationStepId(),
        firstRow.sourceSegmentId(),
        "The first sentence. There is a follow-up clause.");
    confirmRow(
        project.id(),
        importSummary.documentId(),
        importSummary.initialTranslationStepId(),
        secondRow.sourceSegmentId(),
        "The second sentence.");

    String splitTokenId =
        DocumentSourceTokenCodec.tokenize(firstRow.sourceText()).stream()
            .filter(token -> token.value().contains("문장입니다."))
            .findFirst()
            .orElseThrow()
            .tokenId();

    SplitDocumentSegmentSummary splitSummary =
        Objects.requireNonNull(
            webTestClient
                .post()
                .uri(
                    "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
                    project.id(),
                    importSummary.documentId(),
                    importSummary.activeSegmentationId(),
                    firstRow.sourceSegmentId())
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
                .isOk()
                .expectBody(SplitDocumentSegmentSummary.class)
                .returnResult()
                .getResponseBody());

    assertThat(splitSummary.staleTranslationCount()).isEqualTo(1);

    TranslationStepDetail splitStep =
        getTranslationStep(
            project.id(), importSummary.documentId(), importSummary.initialTranslationStepId());
    TranslationStepRowSummary preservedRow = rowByStringId(splitStep, "slot-2");

    assertThat(splitStep.rows()).hasSize(3);
    assertThat(preservedRow.targetText()).isEqualTo("The second sentence.");
    assertThat(preservedRow.status()).isEqualTo("CONFIRMED");
    assertThat(preservedRow.sourceChanged()).isFalse();
    assertThat(
            splitStep.rows().stream()
                .filter(row -> row.stringId().startsWith("slot-1["))
                .allMatch(TranslationStepRowSummary::sourceChanged))
        .isTrue();

    ResegmentDocumentSummary resegmented =
        Objects.requireNonNull(
            webTestClient
                .post()
                .uri(
                    "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/resegment",
                    project.id(),
                    importSummary.documentId(),
                    splitSummary.segmentationId())
                .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(ResegmentDocumentSummary.class)
                .returnResult()
                .getResponseBody());

    assertThat(resegmented.staleTranslationCount()).isEqualTo(1);

    TranslationStepDetail resegmentedStep =
        getTranslationStep(
            project.id(), importSummary.documentId(), importSummary.initialTranslationStepId());
    TranslationStepRowSummary recoveredRow = rowByStringId(resegmentedStep, "slot-2");

    assertThat(resegmentedStep.rows()).hasSize(2);
    assertThat(recoveredRow.targetText()).isEqualTo("The second sentence.");
    assertThat(recoveredRow.status()).isEqualTo("CONFIRMED");
    assertThat(recoveredRow.sourceChanged()).isFalse();
  }

  @Test
  void exportRequestRestoresConsumedBoundaryLinebreakBetweenSplitRows() {
    UUID exportArtifactId = UUID.randomUUID();
    String linebreak = "<ph:linebreak;_id=1;_class=explicit-event/>";
    ProjectSummary project = createProject("Export Boundary Project");
    when(generateExportArtifact.apply(any()))
        .thenReturn(
            GenerateExportArtifactResponse.newBuilder()
                .setExportArtifactId(exportArtifactId.toString())
                .setBlobKey("tenants/x/source-packages/y/exports/z/proof-en-US.docx")
                .setArtifactChecksum("checksum-1")
                .setArtifactSizeBytes(128)
                .setFileName("proof-en-US.docx")
                .build());

    DocumentImportSummary importSummary =
        importDocument(
            project.id(),
            "incoming/export-boundary.docx",
            "export-boundary.docx",
            "ko-KR",
            "en-US",
            List.of("Alpha" + linebreak + "Beta"));

    TranslationStepDetail initialStep =
        getTranslationStep(
            project.id(), importSummary.documentId(), importSummary.initialTranslationStepId());
    String splitTokenId =
        DocumentSourceTokenCodec.tokenize(initialStep.rows().get(0).sourceText()).stream()
            .filter(
                token ->
                    DocumentSourceTokenCodec.isExplicitLinebreakPlaceholderToken(token.value()))
            .findFirst()
            .orElseThrow()
            .tokenId();

    SplitDocumentSegmentSummary splitSummary =
        Objects.requireNonNull(
            webTestClient
                .post()
                .uri(
                    "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split",
                    project.id(),
                    importSummary.documentId(),
                    importSummary.activeSegmentationId(),
                    initialStep.rows().get(0).sourceSegmentId())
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
                .isOk()
                .expectBody(SplitDocumentSegmentSummary.class)
                .returnResult()
                .getResponseBody());

    TranslationStepDetail splitStep =
        getTranslationStep(
            project.id(), importSummary.documentId(), importSummary.initialTranslationStepId());
    assertThat(splitStep.rows()).hasSize(2);
    assertThat(splitStep.rows().get(0).sourceText()).isEqualTo("Alpha");
    assertThat(splitStep.rows().get(1).sourceText()).isEqualTo("Beta");

    confirmRow(
        project.id(),
        importSummary.documentId(),
        importSummary.initialTranslationStepId(),
        splitStep.rows().get(0).sourceSegmentId(),
        "Bonjour");
    confirmRow(
        project.id(),
        importSummary.documentId(),
        importSummary.initialTranslationStepId(),
        splitStep.rows().get(1).sourceSegmentId(),
        "Monde");

    webTestClient
        .post()
        .uri(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/handoff",
            project.id(),
            importSummary.documentId(),
            importSummary.initialTranslationStepId())
        .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
        .exchange()
        .expectStatus()
        .isOk();

    webTestClient
        .post()
        .uri(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/exports",
            project.id(),
            importSummary.documentId(),
            importSummary.initialTranslationStepId())
        .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{\"fileName\":\"proof-en-US.docx\"}")
        .exchange()
        .expectStatus()
        .isOk();

    ArgumentCaptor<GenerateExportArtifactRequest> requestCaptor =
        ArgumentCaptor.forClass(GenerateExportArtifactRequest.class);
    verify(generateExportArtifact).apply(requestCaptor.capture());
    GenerateExportArtifactRequest request = requestCaptor.getValue();
    assertThat(request.getMaterializedSlotsCount()).isEqualTo(1);
    assertThat(request.getMaterializedSlots(0).getTargetText())
        .isEqualTo("Bonjour" + linebreak + "Monde");
    assertThat(splitSummary.leftEndOffset()).isLessThan(splitSummary.rightStartOffset());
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
      UUID projectId,
      String blobPath,
      String documentName,
      String sourceLang,
      String targetLang,
      List<String> sourceRows) {
    UUID sourcePackageId = UUID.randomUUID();
    PackagePartSummary.Builder packagePart =
        PackagePartSummary.newBuilder()
            .setPackagePartId(UUID.randomUUID().toString())
            .setName("word/document.xml")
            .setOrdinal(1)
            .setReinsertionSlotCount(sourceRows.size());
    for (int index = 0; index < sourceRows.size(); index += 1) {
      packagePart.addReinsertionSlots(slotSummary(index + 1, sourceRows.get(index)));
    }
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
                .addPackageParts(packagePart.build())
                .build());

    return Objects.requireNonNull(
        webTestClient
            .post()
            .uri("/api/projects/{projectId}/document-imports", projectId)
            .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(
                """
                {
                  "blobPath": "%s",
                  "documentName": "%s",
                  "sourceLang": "%s",
                  "targetLang": "%s"
                }
                """
                    .formatted(blobPath, documentName, sourceLang, targetLang))
            .exchange()
            .expectStatus()
            .isCreated()
            .expectBody(DocumentImportSummary.class)
            .returnResult()
            .getResponseBody());
  }

  private TranslationStepDetail getTranslationStep(UUID projectId, UUID documentId, UUID stepId) {
    return Objects.requireNonNull(
        webTestClient
            .get()
            .uri(
                "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
                projectId,
                documentId,
                stepId)
            .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(TranslationStepDetail.class)
            .returnResult()
            .getResponseBody());
  }

  private void confirmRow(
      UUID projectId, UUID documentId, UUID stepId, UUID sourceSegmentId, String targetText) {
    webTestClient
        .put()
        .uri(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
            projectId,
            documentId,
            stepId,
            sourceSegmentId)
        .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{\"targetText\":\"" + targetText + "\"}")
        .exchange()
        .expectStatus()
        .isOk();
  }

  private static TranslationStepRowSummary rowByStringId(
      TranslationStepDetail detail, String stringId) {
    return detail.rows().stream()
        .filter(row -> stringId.equals(row.stringId()))
        .findFirst()
        .orElseThrow(() -> new IllegalStateException("Missing translation row for " + stringId));
  }

  private ReinsertionSlotSummary slotSummary(int ordinal, String sourcePlainText) {
    return ReinsertionSlotSummary.newBuilder()
        .setReinsertionSlotId(UUID.randomUUID().toString())
        .setOrdinal(ordinal)
        .setBoundaryBefore(ordinal == 1 ? "NONE" : "HARD")
        .setBoundaryAfter("HARD")
        .setSourcePlainText(sourcePlainText)
        .setSourceCodedText(sourcePlainText)
        .setSourceFingerprint("fp-" + ordinal)
        .setFmtReinsertionCapable(false)
        .setStringId("slot-" + ordinal)
        .build();
  }
}
