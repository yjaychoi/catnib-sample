package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import com.catnib.poc.editor.usecase.authz.EditorRoleBindingStore;
import com.catnib.poc.editor.usecase.blobtransfer.MultipartBlobTransferSession;
import com.catnib.poc.platform.authz.ResourceRole;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.authz.RoleBindingMutation;
import com.catnib.poc.platform.cache.CacheLookup;
import com.catnib.poc.platform.cache.CacheRegion;
import com.catnib.poc.platform.cache.CacheValue;
import com.catnib.poc.platform.storage.model.BlobKey;
import com.catnib.poc.platform.storage.transfer.BlobTransferAuthRequirement;
import com.catnib.poc.platform.storage.transfer.BlobTransferCapabilities;
import com.catnib.poc.platform.storage.transfer.BlobTransferDescriptor;
import com.catnib.poc.platform.storage.transfer.BlobTransferHttpMethod;
import com.catnib.poc.platform.storage.transfer.BlobTransferIssuer;
import com.catnib.poc.platform.storage.transfer.BlobTransferKind;
import com.catnib.poc.platform.storage.transfer.MultipartCreateDescriptorResponse;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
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
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

@BaseSpringBootNoKafkaTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
@DisplayName("Blob transfer integration")
class BlobTransferIntegrationTest extends AbstractEditorPostgresTest {

  static final String TENANT_ID = "00000000-0000-0000-0000-000000000002";
  static final String OWNER_USER_ID = "00000000-0000-0000-0000-000000000002";
  static final String NON_OWNER_USER_ID = "00000000-0000-0000-0000-000000000003";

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

    @Bean
    @Primary
    @SuppressWarnings("unchecked")
    CacheRegion<MultipartBlobTransferSession> multipartBlobTransferSessionRegion() {
      return (CacheRegion<MultipartBlobTransferSession>) mock(CacheRegion.class);
    }
  }

  @LocalServerPort private int port;

  @Autowired private ProjectRepository projectRepository;
  @Autowired private EditorRoleBindingStore roleBindingStore;
  @Autowired private CacheRegion<MultipartBlobTransferSession> multipartBlobTransferSessionRegion;

  @MockitoBean private BlobTransferIssuer blobTransferIssuer;

  private final Map<String, Object> cachedSessions = new ConcurrentHashMap<>();

  private WebTestClient webTestClient;

  @BeforeEach
  void setUp() {
    projectRepository.deleteAll();
    cachedSessions.clear();
    webTestClient =
        WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + port)
            .responseTimeout(Duration.ofSeconds(30))
            .build();

    when(blobTransferIssuer.capabilities()).thenReturn(new BlobTransferCapabilities(true));
    when(blobTransferIssuer.issueDownload(any(BlobKey.class), any(URI.class)))
        .thenAnswer(invocation -> descriptor(BlobTransferKind.DOWNLOAD, invocation.getArgument(0)));
    when(blobTransferIssuer.issueUpload(any(BlobKey.class), anyString(), anyLong(), any(URI.class)))
        .thenAnswer(
            invocation ->
                new BlobTransferDescriptor(
                    BlobTransferKind.UPLOAD,
                    BlobTransferHttpMethod.PUT,
                    "https://uploads.example.invalid/"
                        + ((BlobKey) invocation.getArgument(0)).value(),
                    Map.of(
                        "Content-Type",
                        invocation.getArgument(1),
                        "Content-Length",
                        String.valueOf(invocation.getArgument(2))),
                    Instant.now().plusSeconds(300),
                    true,
                    false,
                    BlobTransferAuthRequirement.NONE,
                    null,
                    java.util.List.of("ETag")));
    when(blobTransferIssuer.issueMultipartCreate(any(BlobKey.class), anyString(), any(URI.class)))
        .thenAnswer(
            invocation -> descriptor(BlobTransferKind.MULTIPART_CREATE, invocation.getArgument(0)));
    when(blobTransferIssuer.issueMultipartPart(
            any(BlobKey.class), anyString(), anyInt(), any(URI.class)))
        .thenAnswer(
            invocation ->
                descriptor(BlobTransferKind.MULTIPART_UPLOAD_PART, invocation.getArgument(0)));
    when(blobTransferIssuer.issueMultipartComplete(
            any(BlobKey.class), anyString(), anyList(), any(URI.class)))
        .thenAnswer(
            invocation ->
                new BlobTransferDescriptor(
                    BlobTransferKind.MULTIPART_COMPLETE,
                    BlobTransferHttpMethod.POST,
                    "https://complete.example.invalid/"
                        + ((BlobKey) invocation.getArgument(0)).value(),
                    Map.of(),
                    Instant.now().plusSeconds(300),
                    true,
                    false,
                    BlobTransferAuthRequirement.NONE,
                    Base64.getEncoder()
                        .encodeToString(
                            "<CompleteMultipartUpload/>".getBytes(StandardCharsets.UTF_8)),
                    java.util.List.of()));
    when(blobTransferIssuer.issueMultipartAbort(any(BlobKey.class), anyString(), any(URI.class)))
        .thenAnswer(
            invocation -> descriptor(BlobTransferKind.MULTIPART_ABORT, invocation.getArgument(0)));

    doAnswer(
            invocation -> {
              Object value = invocation.getArgument(1);
              Object stored =
                  switch ((CacheValue<?>) value) {
                    case CacheValue.Present<?> present -> present.value();
                    case CacheValue.KnownMissing<?> ignored -> null;
                  };
              cachedSessions.put(invocation.getArgument(0), stored);
              return null;
            })
        .when(multipartBlobTransferSessionRegion)
        .put(anyString(), any(), any());

    when(multipartBlobTransferSessionRegion.getIfPresent(anyString()))
        .thenAnswer(
            invocation -> {
              Object cached = cachedSessions.get(invocation.getArgument(0));
              return cached == null
                  ? CacheLookup.miss()
                  : CacheLookup.hit((MultipartBlobTransferSession) cached);
            });
  }

  @Test
  void issueBlobUploadRequiresProjectWriteAccess() {
    ProjectSummary project = createProject("Blob upload project");

    webTestClient
        .post()
        .uri("/api/projects/{projectId}/blob-transfers/upload", project.id())
        .headers(headers -> headers.setBearerAuth(NON_OWNER_READ_TOKEN))
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(
            """
            {
              "blobPath": "artifacts/report.txt",
              "contentType": "text/plain",
              "contentLength": 42
            }
            """)
        .exchange()
        .expectStatus()
        .isForbidden()
        .expectBody()
        .jsonPath("$.code")
        .isEqualTo("AUTH_FORBIDDEN");
  }

  @Test
  void issueBlobDownloadAllowsViewerBinding() {
    ProjectSummary project = createProject("Blob download project");
    grantProjectRole(project.id(), NON_OWNER_USER_ID, ResourceRole.VIEWER);

    webTestClient
        .post()
        .uri("/api/projects/{projectId}/blob-transfers/download", project.id())
        .headers(headers -> headers.setBearerAuth(NON_OWNER_READ_TOKEN))
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{\"blobPath\":\"artifacts/report with spaces.txt\"}")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.descriptor.kind")
        .isEqualTo("DOWNLOAD")
        .jsonPath("$.descriptor.method")
        .isEqualTo("GET")
        .jsonPath("$.capabilities.multipartUploadSupported")
        .isEqualTo(true);
  }

  @Test
  void multipartCreateRejectsUnsupportedRuntimeBeforeMutatingSessionState() {
    ProjectSummary project = createProject("Multipart unsupported project");
    when(blobTransferIssuer.capabilities()).thenReturn(new BlobTransferCapabilities(false));

    webTestClient
        .post()
        .uri("/api/projects/{projectId}/blob-transfers/multipart/create", project.id())
        .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(
            """
            {
              "blobPath": "artifacts/report.txt",
              "contentType": "text/plain"
            }
            """)
        .exchange()
        .expectStatus()
        .isBadRequest()
        .expectBody()
        .jsonPath("$.code")
        .isEqualTo("BAD_REQUEST")
        .jsonPath("$.message")
        .isEqualTo("Multipart uploads are not supported for this runtime");

    assertThat(cachedSessions).isEmpty();
    verify(blobTransferIssuer, never())
        .issueMultipartCreate(any(BlobKey.class), anyString(), any(URI.class));
  }

  @Test
  void multipartSessionRequiresBindingBeforePartIssuance() {
    ProjectSummary project = createProject("Multipart bind project");

    MultipartCreateDescriptorResponse createResponse =
        Objects.requireNonNull(
            webTestClient
                .post()
                .uri("/api/projects/{projectId}/blob-transfers/multipart/create", project.id())
                .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(
                    """
                    {
                      "blobPath": "artifacts/report.txt",
                      "contentType": "text/plain"
                    }
                    """)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(MultipartCreateDescriptorResponse.class)
                .returnResult()
                .getResponseBody());

    webTestClient
        .post()
        .uri("/api/projects/{projectId}/blob-transfers/multipart/parts", project.id())
        .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(
            """
            {
              "sessionToken": "%s",
              "partNumber": 1
            }
            """
                .formatted(createResponse.sessionToken()))
        .exchange()
        .expectStatus()
        .isBadRequest();
  }

  @Test
  void multipartSessionStaysOpaqueAndBoundToIssuingUser() {
    ProjectSummary project = createProject("Multipart opaque project");

    MultipartCreateDescriptorResponse createResponse =
        Objects.requireNonNull(
            webTestClient
                .post()
                .uri("/api/projects/{projectId}/blob-transfers/multipart/create", project.id())
                .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(
                    """
                    {
                      "blobPath": "artifacts/archive.zip",
                      "contentType": "application/zip"
                    }
                    """)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(MultipartCreateDescriptorResponse.class)
                .returnResult()
                .getResponseBody());

    assertThat(createResponse.sessionToken()).doesNotContain("upload-123");
    assertThat(createResponse.descriptor().kind()).isEqualTo(BlobTransferKind.MULTIPART_CREATE);

    webTestClient
        .post()
        .uri("/api/projects/{projectId}/blob-transfers/multipart/bind", project.id())
        .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(
            """
            {
              "sessionToken": "%s",
              "uploadId": "upload-123"
            }
            """
                .formatted(createResponse.sessionToken()))
        .exchange()
        .expectStatus()
        .isNoContent();

    webTestClient
        .post()
        .uri("/api/projects/{projectId}/blob-transfers/multipart/parts", project.id())
        .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(
            """
            {
              "sessionToken": "%s",
              "partNumber": 1
            }
            """
                .formatted(createResponse.sessionToken()))
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.descriptor.kind")
        .isEqualTo("MULTIPART_UPLOAD_PART");

    webTestClient
        .post()
        .uri("/api/projects/{projectId}/blob-transfers/multipart/complete", project.id())
        .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(
            """
            {
              "sessionToken": "%s",
              "parts": [
                {
                  "partNumber": 1,
                  "etag": "\\"etag-1\\""
                }
              ]
            }
            """
                .formatted(createResponse.sessionToken()))
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.descriptor.kind")
        .isEqualTo("MULTIPART_COMPLETE")
        .jsonPath("$.descriptor.payloadBase64")
        .isNotEmpty();

    webTestClient
        .post()
        .uri("/api/projects/{projectId}/blob-transfers/multipart/abort", project.id())
        .headers(headers -> headers.setBearerAuth(OWNER_WRITE_TOKEN))
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{\"sessionToken\":\"" + createResponse.sessionToken() + "\"}")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.descriptor.kind")
        .isEqualTo("MULTIPART_ABORT");

    webTestClient
        .post()
        .uri("/api/projects/{projectId}/blob-transfers/multipart/parts", project.id())
        .headers(headers -> headers.setBearerAuth(NON_OWNER_ADMIN_TOKEN))
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(
            """
            {
              "sessionToken": "%s",
              "partNumber": 2
            }
            """
                .formatted(createResponse.sessionToken()))
        .exchange()
        .expectStatus()
        .isNotFound();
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

  private void grantProjectRole(UUID projectId, String userId, ResourceRole role) {
    roleBindingStore.upsert(
        new RoleBindingMutation(
            UUID.fromString(TENANT_ID),
            ResourceType.PROJECT,
            projectId,
            UUID.fromString(userId),
            role));
  }

  private BlobTransferDescriptor descriptor(BlobTransferKind kind, BlobKey key) {
    return new BlobTransferDescriptor(
        kind,
        switch (kind) {
          case DOWNLOAD -> BlobTransferHttpMethod.GET;
          case MULTIPART_CREATE, MULTIPART_COMPLETE -> BlobTransferHttpMethod.POST;
          case MULTIPART_ABORT -> BlobTransferHttpMethod.DELETE;
          default -> BlobTransferHttpMethod.PUT;
        },
        "https://transfers.example.invalid/" + key.value(),
        Map.of(),
        Instant.now().plusSeconds(300),
        true,
        kind == BlobTransferKind.DOWNLOAD,
        BlobTransferAuthRequirement.NONE,
        null,
        kind == BlobTransferKind.MULTIPART_UPLOAD_PART
            ? java.util.List.of("ETag")
            : java.util.List.of());
  }
}
