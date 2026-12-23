package com.catnib.poc.documentio.api.grpc.documentio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.contracts.documentio.DeleteSourcePackageRequest;
import com.catnib.poc.contracts.documentio.DeleteSourcePackageResponse;
import com.catnib.poc.contracts.documentio.GenerateExportArtifactRequest;
import com.catnib.poc.contracts.documentio.GenerateExportArtifactResponse;
import com.catnib.poc.contracts.documentio.GetExportArtifactRequest;
import com.catnib.poc.contracts.documentio.GetExportArtifactResponse;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyRequest;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyResponse;
import com.catnib.poc.contracts.documentio.ImportSourcePackageRequest;
import com.catnib.poc.contracts.documentio.ImportSourcePackageResponse;
import com.catnib.poc.documentio.usecase.exports.GenerateExportArtifact;
import com.catnib.poc.documentio.usecase.exports.GetExportArtifact;
import com.catnib.poc.documentio.usecase.imports.DeleteSourcePackage;
import com.catnib.poc.documentio.usecase.imports.GetSourcePackageTopology;
import com.catnib.poc.documentio.usecase.imports.ImportSourcePackage;
import com.catnib.poc.platform.TenantIds;
import com.catnib.poc.platform.UserIds;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class DocumentIoGrpcHandlerTest {

  private final ImportSourcePackage importSourcePackage = mock(ImportSourcePackage.class);
  private final GetSourcePackageTopology getSourcePackageTopology =
      mock(GetSourcePackageTopology.class);
  private final DeleteSourcePackage deleteSourcePackage = mock(DeleteSourcePackage.class);
  private final GenerateExportArtifact generateExportArtifact = mock(GenerateExportArtifact.class);
  private final GetExportArtifact getExportArtifact = mock(GetExportArtifact.class);
  private final DocumentIoGrpcHandler handler =
      new DocumentIoGrpcHandler(
          importSourcePackage,
          getSourcePackageTopology,
          deleteSourcePackage,
          generateExportArtifact,
          getExportArtifact);

  @Test
  void importSourcePackageDelegatesToUseCase() {
    ImportSourcePackageRequest request =
        ImportSourcePackageRequest.newBuilder()
            .setTenantId(TenantIds.DEFAULT_TENANT.toString())
            .setUserId(UserIds.DEFAULT_USER.toString())
            .setProjectId("11111111-1111-1111-1111-111111111111")
            .setDocumentName("proof.docx")
            .setSourceLang("ko-KR")
            .setSourceBlobKey("tenants/x/projects/y/imports/proof.docx")
            .build();
    ImportSourcePackageResponse expected =
        ImportSourcePackageResponse.newBuilder()
            .setSourcePackageId("22222222-2222-2222-2222-222222222222")
            .setFormatKind("docx")
            .build();
    when(importSourcePackage.execute(request)).thenReturn(expected);
    TestStreamObserver<ImportSourcePackageResponse> observer = new TestStreamObserver<>();

    handler.importSourcePackage(request, observer);

    verify(importSourcePackage).execute(request);
    assertThat(observer.response.get()).isEqualTo(expected);
    assertThat(observer.error.get()).isNull();
  }

  @Test
  void getSourcePackageTopologyDelegatesToUseCase() {
    GetSourcePackageTopologyRequest request =
        GetSourcePackageTopologyRequest.newBuilder()
            .setTenantId(TenantIds.DEFAULT_TENANT.toString())
            .setUserId(UserIds.DEFAULT_USER.toString())
            .setSourcePackageId("33333333-3333-3333-3333-333333333333")
            .build();
    GetSourcePackageTopologyResponse expected =
        GetSourcePackageTopologyResponse.newBuilder()
            .setSourcePackageId(request.getSourcePackageId())
            .setSourceLang("ko-KR")
            .setFormatKind("docx")
            .build();
    when(getSourcePackageTopology.execute(request)).thenReturn(expected);
    TestStreamObserver<GetSourcePackageTopologyResponse> observer = new TestStreamObserver<>();

    handler.getSourcePackageTopology(request, observer);

    verify(getSourcePackageTopology).execute(request);
    assertThat(observer.response.get()).isEqualTo(expected);
    assertThat(observer.error.get()).isNull();
  }

  @Test
  void deleteSourcePackageDelegatesToUseCase() {
    DeleteSourcePackageRequest request =
        DeleteSourcePackageRequest.newBuilder()
            .setTenantId(TenantIds.DEFAULT_TENANT.toString())
            .setUserId(UserIds.DEFAULT_USER.toString())
            .setSourcePackageId("44444444-4444-4444-4444-444444444444")
            .build();
    DeleteSourcePackageResponse expected =
        DeleteSourcePackageResponse.newBuilder()
            .setSourcePackageId(request.getSourcePackageId())
            .build();
    when(deleteSourcePackage.execute(request)).thenReturn(expected);
    TestStreamObserver<DeleteSourcePackageResponse> observer = new TestStreamObserver<>();

    handler.deleteSourcePackage(request, observer);

    verify(deleteSourcePackage).execute(request);
    assertThat(observer.response.get()).isEqualTo(expected);
    assertThat(observer.error.get()).isNull();
  }

  @Test
  void generateExportArtifactDelegatesToUseCase() {
    GenerateExportArtifactRequest request =
        GenerateExportArtifactRequest.newBuilder()
            .setTenantId(TenantIds.DEFAULT_TENANT.toString())
            .setUserId(UserIds.DEFAULT_USER.toString())
            .setDocumentId("55555555-5555-5555-5555-555555555555")
            .setSourcePackageId("66666666-6666-6666-6666-666666666666")
            .setTranslationStepId("77777777-7777-7777-7777-777777777777")
            .setTargetLang("en-US")
            .setSuggestedFileName("proof-en-US.docx")
            .build();
    GenerateExportArtifactResponse expected =
        GenerateExportArtifactResponse.newBuilder()
            .setExportArtifactId("88888888-8888-8888-8888-888888888888")
            .setBlobKey("tenants/x/source-packages/y/exports/z/proof-en-US.docx")
            .setArtifactChecksum("abc123")
            .setArtifactSizeBytes(42)
            .setFileName("proof-en-US.docx")
            .build();
    when(generateExportArtifact.execute(request)).thenReturn(expected);
    TestStreamObserver<GenerateExportArtifactResponse> observer = new TestStreamObserver<>();

    handler.generateExportArtifact(request, observer);

    verify(generateExportArtifact).execute(request);
    assertThat(observer.response.get()).isEqualTo(expected);
    assertThat(observer.error.get()).isNull();
  }

  @Test
  void getExportArtifactDelegatesToUseCase() {
    GetExportArtifactRequest request =
        GetExportArtifactRequest.newBuilder()
            .setTenantId(TenantIds.DEFAULT_TENANT.toString())
            .setUserId(UserIds.DEFAULT_USER.toString())
            .setExportArtifactId("99999999-9999-9999-9999-999999999999")
            .build();
    GetExportArtifactResponse expected =
        GetExportArtifactResponse.newBuilder()
            .setExportArtifactId(request.getExportArtifactId())
            .setTargetLang("en-US")
            .setFileName("proof-en-US.docx")
            .setBlobKey("tenants/x/source-packages/y/exports/z/proof-en-US.docx")
            .setArtifactChecksum("abc123")
            .setArtifactSizeBytes(42)
            .build();
    when(getExportArtifact.execute(request)).thenReturn(expected);
    TestStreamObserver<GetExportArtifactResponse> observer = new TestStreamObserver<>();

    handler.getExportArtifact(request, observer);

    verify(getExportArtifact).execute(request);
    assertThat(observer.response.get()).isEqualTo(expected);
    assertThat(observer.error.get()).isNull();
  }

  @Test
  void rejectedImportsKeepTheirReasonButUnexpectedFailuresDoNot() {
    ImportSourcePackageRequest request = ImportSourcePackageRequest.getDefaultInstance();
    when(importSourcePackage.execute(request))
        .thenThrow(new PublicBadRequestException("Invalid or unreadable DOCX upload"))
        .thenThrow(new IllegalStateException("/internal/path/detail"));

    TestStreamObserver<ImportSourcePackageResponse> rejected = new TestStreamObserver<>();
    handler.importSourcePackage(request, rejected);
    assertThat(rejected.error.get().getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT);
    assertThat(rejected.error.get().getStatus().getDescription())
        .isEqualTo("Invalid or unreadable DOCX upload");

    TestStreamObserver<ImportSourcePackageResponse> failed = new TestStreamObserver<>();
    handler.importSourcePackage(request, failed);
    assertThat(failed.error.get().getStatus().getCode()).isEqualTo(Status.Code.INTERNAL);
    assertThat(failed.error.get().getStatus().getDescription()).doesNotContain("/internal");
  }

  private static final class TestStreamObserver<T> implements StreamObserver<T> {
    private final AtomicReference<T> response = new AtomicReference<>();
    private final AtomicReference<StatusRuntimeException> error = new AtomicReference<>();

    @Override
    public void onNext(T value) {
      response.set(value);
    }

    @Override
    public void onError(Throwable throwable) {
      error.set((StatusRuntimeException) throwable);
    }

    @Override
    public void onCompleted() {}
  }
}
