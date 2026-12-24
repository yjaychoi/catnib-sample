package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.desktop.security.DesktopSecurityFilter;
import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import com.catnib.poc.editor.dto.documentimport.DocumentImportSummary;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import com.catnib.poc.editor.dto.translationstep.TranslationStepDetail;
import com.catnib.poc.platform.storage.transfer.BlobTransferDescriptorResponse;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.reactive.server.WebTestClient;

@BaseDesktopIntegrationTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "catnib.desktop.auth.mode=STRICT",
      "catnib.desktop.secret-negotiation.enabled=false"
    })
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class DesktopDocumentImportIntegrationTest {

  private static final String DESKTOP_SECRET =
      "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
  private static final String DOCX_CONTENT_TYPE =
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

  @LocalServerPort private int port;

  @Autowired private DesktopSecurityFilter desktopSecurityFilter;

  private WebTestClient webClient;

  @BeforeEach
  void setUp() {
    desktopSecurityFilter.setExpectedSecret(DESKTOP_SECRET);
    webClient =
        WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + port)
            .defaultHeader("X-Catnib-Desktop-Auth", DESKTOP_SECRET)
            .build();
  }

  @Test
  void importingSameNamedFileIntoDifferentProjectsDoesNotCollideOnAnchorKey() throws IOException {
    byte[] sourcePackageBytes = Files.readAllBytes(resolveValidationTarget("proof.docx"));
    ProjectSummary firstProject = createProject("Project One");
    ProjectSummary secondProject = createProject("Project Two");

    DocumentImportSummary firstImport =
        importDocument(firstProject, "incoming/project-one-proof.docx", sourcePackageBytes);
    DocumentImportSummary secondImport =
        importDocument(secondProject, "incoming/project-two-proof.docx", sourcePackageBytes);

    assertThat(firstImport.documentId()).isNotNull();
    assertThat(secondImport.documentId()).isNotNull();
    assertThat(secondImport.documentId()).isNotEqualTo(firstImport.documentId());
    assertThat(secondImport.sourcePackageId()).isNotEqualTo(firstImport.sourcePackageId());
  }

  @Test
  void desktopDraftUpdatesUsePortableWorkflowSql() throws IOException {
    byte[] sourcePackageBytes = createSampleDocx();
    ProjectSummary project = createProject("Draft Workflow Project");
    DocumentImportSummary importSummary =
        importDocument(project, "incoming/draft-proof.docx", sourcePackageBytes);

    TranslationStepDetail detail =
        Objects.requireNonNull(
            webClient
                .get()
                .uri(
                    "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}",
                    project.id(),
                    importSummary.documentId(),
                    importSummary.initialTranslationStepId())
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(TranslationStepDetail.class)
                .returnResult()
                .getResponseBody());
    assertThat(detail.rows()).isNotEmpty();
    assertThat(detail.rows()).allMatch(row -> "NOT_STARTED".equals(row.status()));

    webClient
        .patch()
        .uri(
            "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/translations/{segmentId}",
            project.id(),
            importSummary.documentId(),
            importSummary.initialTranslationStepId(),
            detail.rows().getFirst().sourceSegmentId())
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{\"targetText\":\"Desktop draft text.\"}")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.status")
        .isEqualTo("DRAFT");
  }

  private DocumentImportSummary importDocument(
      ProjectSummary project, String blobPath, byte[] sourcePackageBytes) {
    BlobTransferDescriptorResponse uploadDescriptor =
        Objects.requireNonNull(
            webClient
                .post()
                .uri("/api/projects/{projectId}/document-imports/upload", project.id())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(
                    """
                    {
                      "blobPath": "%s",
                      "contentType": "%s",
                      "contentLength": %d
                    }
                    """
                        .formatted(blobPath, DOCX_CONTENT_TYPE, sourcePackageBytes.length))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(BlobTransferDescriptorResponse.class)
                .returnResult()
                .getResponseBody());

    webClient
        .put()
        .uri(URI.create(uploadDescriptor.descriptor().url()))
        .headers(headers -> uploadDescriptor.descriptor().headers().forEach(headers::add))
        .bodyValue(sourcePackageBytes)
        .exchange()
        .expectStatus()
        .isCreated();

    return Objects.requireNonNull(
        webClient
            .post()
            .uri("/api/projects/{projectId}/document-imports", project.id())
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(
                """
                {
                  "blobPath": "%s",
                  "documentName": "proof.docx",
                  "sourceLang": "ko-KR",
                  "targetLang": "en-US"
                }
                """
                    .formatted(blobPath))
            .exchange()
            .expectStatus()
            .isCreated()
            .expectBody(DocumentImportSummary.class)
            .returnResult()
            .getResponseBody());
  }

  private ProjectSummary createProject(String name) {
    return Objects.requireNonNull(
        webClient
            .post()
            .uri("/api/projects")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"name\":\"" + name + "\"}")
            .exchange()
            .expectStatus()
            .isCreated()
            .expectBody(ProjectSummary.class)
            .returnResult()
            .getResponseBody());
  }

  private Path resolveValidationTarget(String fileName) {
    Path workingDirectory = Path.of("").toAbsolutePath();
    List<Path> candidates =
        List.of(
            workingDirectory.resolve(
                "forks/okapi-experiments/sample-apps/validation-targets/" + fileName),
            workingDirectory.resolve(
                "../forks/okapi-experiments/sample-apps/validation-targets/" + fileName),
            workingDirectory.resolve(
                "../../forks/okapi-experiments/sample-apps/validation-targets/" + fileName),
            workingDirectory.resolve(
                "../../../forks/okapi-experiments/sample-apps/validation-targets/" + fileName));

    return candidates.stream()
        .map(Path::normalize)
        .filter(Files::exists)
        .findFirst()
        .orElseThrow(
            () ->
                new IllegalStateException(
                    "Could not locate validation target "
                        + fileName
                        + " from "
                        + workingDirectory));
  }
}
