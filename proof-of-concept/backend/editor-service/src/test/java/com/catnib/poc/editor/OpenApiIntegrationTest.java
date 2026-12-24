package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.editor.usecase.authz.CheckResourceAccess;
import com.catnib.poc.editor.usecase.blobtransfer.BindMultipartUpload;
import com.catnib.poc.editor.usecase.blobtransfer.IssueBlobDownload;
import com.catnib.poc.editor.usecase.blobtransfer.IssueBlobUpload;
import com.catnib.poc.editor.usecase.blobtransfer.IssueMultipartAbort;
import com.catnib.poc.editor.usecase.blobtransfer.IssueMultipartComplete;
import com.catnib.poc.editor.usecase.blobtransfer.IssueMultipartCreate;
import com.catnib.poc.editor.usecase.blobtransfer.IssueMultipartPart;
import com.catnib.poc.editor.usecase.document.ListDocuments;
import com.catnib.poc.editor.usecase.documentannotation.GetDocumentSegmentAnnotation;
import com.catnib.poc.editor.usecase.documentannotation.UpdateDocumentSegmentAnnotation;
import com.catnib.poc.editor.usecase.documenteditor.GetDocumentEditor;
import com.catnib.poc.editor.usecase.documentimport.CreateDocumentImport;
import com.catnib.poc.editor.usecase.documentsegment.JoinDocumentSegmentWithNext;
import com.catnib.poc.editor.usecase.documentsegment.ListDocumentSegments;
import com.catnib.poc.editor.usecase.documentsegment.ResegmentDocument;
import com.catnib.poc.editor.usecase.documentsegment.SearchMatchingDocumentSegmentIndices;
import com.catnib.poc.editor.usecase.documentsegment.SplitDocumentSegment;
import com.catnib.poc.editor.usecase.project.CreateProject;
import com.catnib.poc.editor.usecase.project.GetProject;
import com.catnib.poc.editor.usecase.project.ListProjects;
import com.catnib.poc.editor.usecase.translationstep.ConfirmTranslationStepRow;
import com.catnib.poc.editor.usecase.translationstep.CreateTranslationStep;
import com.catnib.poc.editor.usecase.translationstep.CreateTranslationStepExport;
import com.catnib.poc.editor.usecase.translationstep.GetTranslationStep;
import com.catnib.poc.editor.usecase.translationstep.HandoffTranslationStep;
import com.catnib.poc.editor.usecase.translationstep.JoinTranslationStepSourceSegmentWithNext;
import com.catnib.poc.editor.usecase.translationstep.ResegmentTranslationStepSource;
import com.catnib.poc.editor.usecase.translationstep.SplitTranslationStepSourceSegment;
import com.catnib.poc.editor.usecase.translationstep.UpdateTranslationStepDraft;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import com.catnib.poc.platform.test.OpenApiProbeTestConfiguration;
import com.catnib.poc.platform.test.OpenApiPublicContractAssertions;
import com.catnib.poc.platform.test.OpenApiRequestContextProbe;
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

/**
 * Integration test for OpenAPI specification accessibility. Disables persistence auto-config to
 * avoid PostgreSQL/Docker dependencies.
 */
@BaseSpringBootNoKafkaTest(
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

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private CreateProject createProject;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private GetProject getProject;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private ListProjects listProjects;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private CheckResourceAccess checkResourceAccess;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private IssueBlobDownload issueBlobDownload;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private IssueBlobUpload issueBlobUpload;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private IssueMultipartCreate issueMultipartCreate;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private BindMultipartUpload bindMultipartUpload;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private IssueMultipartPart issueMultipartPart;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private IssueMultipartComplete issueMultipartComplete;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private IssueMultipartAbort issueMultipartAbort;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private CreateDocumentImport createDocumentImport;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private ListDocuments listDocuments;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private GetDocumentEditor getDocumentEditor;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private ListDocumentSegments listDocumentSegments;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private SearchMatchingDocumentSegmentIndices searchMatchingDocumentSegmentIndices;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private GetDocumentSegmentAnnotation getDocumentSegmentAnnotation;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private UpdateDocumentSegmentAnnotation updateDocumentSegmentAnnotation;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private SplitDocumentSegment splitDocumentSegment;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private JoinDocumentSegmentWithNext joinDocumentSegmentWithNext;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private ResegmentDocument resegmentDocument;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private CreateTranslationStep createTranslationStep;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private GetTranslationStep getTranslationStep;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private ConfirmTranslationStepRow confirmTranslationStepRow;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private UpdateTranslationStepDraft updateTranslationStepDraft;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private HandoffTranslationStep handoffTranslationStep;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private CreateTranslationStepExport createTranslationStepExport;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private SplitTranslationStepSourceSegment splitTranslationStepSourceSegment;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private JoinTranslationStepSourceSegmentWithNext joinTranslationStepSourceSegmentWithNext;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private ResegmentTranslationStepSource resegmentTranslationStepSource;

  @Autowired private ApplicationContext applicationContext;
  @Autowired private OpenApiRequestContextProbe openApiRequestContextProbe;

  @LocalServerPort private int port;

  private WebTestClient webTestClient;

  @BeforeEach
  void setup() {
    this.webTestClient =
        WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + port)
            .responseTimeout(Duration.ofSeconds(20))
            .build();
  }

  @Test
  void openApiContractRemainsPublicAndUnprivileged() {
    OpenApiPublicContractAssertions.assertPublicAndUnprivilegedContract(
        webTestClient, openApiRequestContextProbe, "/editor");
  }

  @Test
  void openApiDoesNotRequireDataSource() {
    OpenApiPublicContractAssertions.assertNoDataSources(applicationContext);
  }

  @Test
  void openApiUsesDescriptorOrientedBlobTransferSchemaNames() {
    webTestClient
        .get()
        .uri("/v3/api-docs")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody(String.class)
        .value(
            body -> {
              assertThat(body)
                  .contains("/api/projects/{projectId}/blob-transfers/multipart/create");
              assertThat(body).contains("/api/projects/{projectId}/blob-transfers/multipart/bind");
              assertThat(body).contains("/api/projects/{projectId}/blob-transfers/multipart/parts");
              assertThat(body)
                  .contains("/api/projects/{projectId}/blob-transfers/multipart/complete");
              assertThat(body).contains("/api/projects/{projectId}/blob-transfers/multipart/abort");
              assertThat(body).contains("BlobTransferDescriptorResponse");
              assertThat(body).contains("MultipartCreateDescriptorResponse");
              assertThat(body).doesNotContain("BlobTransferIssueResponse");
              assertThat(body).doesNotContain("MultipartCreateIssueResponse");
            });
  }

  @Test
  void openApiExposesValidatedProjectListQueryBounds() throws Exception {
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

    JsonNode root = JsonMapper.builder().build().readTree(body);
    JsonNode offsetSchema = parameterSchema(root, "/api/projects", "offset");
    JsonNode limitSchema = parameterSchema(root, "/api/projects", "limit");

    assertThat(offsetSchema.path("minimum").intValue()).isEqualTo(0);
    assertThat(offsetSchema.path("default").intValue()).isEqualTo(0);
    assertThat(limitSchema.path("minimum").intValue()).isEqualTo(1);
    assertThat(limitSchema.path("maximum").intValue()).isEqualTo(200);
    assertThat(limitSchema.path("default").intValue()).isEqualTo(50);
  }

  @Test
  void openApiExposesDocumentEditorReadSurface() {
    webTestClient
        .get()
        .uri("/v3/api-docs")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody(String.class)
        .value(
            body -> {
              assertThat(body).contains("/api/projects/{projectId}/documents");
              assertThat(body).contains("/api/projects/{projectId}/documents/{documentId}/editor");
              assertThat(body)
                  .contains(
                      "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments");
              assertThat(body)
                  .contains(
                      "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/search-matches");
              assertThat(body)
                  .contains(
                      "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/annotation");
              assertThat(body)
                  .contains(
                      "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/split");
              assertThat(body)
                  .contains(
                      "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/segments/{segmentId}/join-next");
              assertThat(body)
                  .contains(
                      "/api/projects/{projectId}/documents/{documentId}/segmentations/{segmentationId}/resegment");
              assertThat(body)
                  .contains(
                      "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/split");
              assertThat(body)
                  .contains(
                      "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments/{segmentId}/join-next");
              assertThat(body)
                  .contains(
                      "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/resegment");
              assertThat(body).contains("DocumentEditorBootstrap");
              assertThat(body).contains("DocumentSegmentAnnotationSummary");
              assertThat(body).contains("SplitDocumentSegmentSummary");
              assertThat(body).contains("JoinDocumentSegmentSummary");
              assertThat(body).contains("ResegmentDocumentSummary");
            });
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
