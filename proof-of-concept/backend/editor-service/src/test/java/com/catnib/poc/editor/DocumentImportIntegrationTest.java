package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.contracts.documentio.DeleteSourcePackageRequest;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyRequest;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyResponse;
import com.catnib.poc.contracts.documentio.ImportSourcePackageRequest;
import com.catnib.poc.contracts.documentio.ImportSourcePackageResponse;
import com.catnib.poc.contracts.documentio.PackagePartSummary;
import com.catnib.poc.contracts.documentio.ReinsertionSlotSummary;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.dto.documentimport.DocumentImportSummary;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import com.catnib.poc.editor.usecase.authz.EditorRoleBindingStore;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.authz.RoleBindingQuery;
import com.catnib.poc.platform.jdbc.RowValueExtractor;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import javax.sql.DataSource;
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
