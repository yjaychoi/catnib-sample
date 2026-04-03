package com.catnib.poc.documentio.api.grpc.documentio;

import com.catnib.poc.contracts.documentio.DeleteSourcePackageRequest;
import com.catnib.poc.contracts.documentio.DeleteSourcePackageResponse;
import com.catnib.poc.contracts.documentio.DocumentIoServiceGrpc;
import com.catnib.poc.contracts.documentio.GenerateExportArtifactRequest;
import com.catnib.poc.contracts.documentio.GenerateExportArtifactResponse;
import com.catnib.poc.contracts.documentio.GetExportArtifactRequest;
import com.catnib.poc.contracts.documentio.GetExportArtifactResponse;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyRequest;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyResponse;
import com.catnib.poc.contracts.documentio.ImportSourcePackageRequest;
import com.catnib.poc.contracts.documentio.ImportSourcePackageResponse;
import com.catnib.poc.documentio.usecase.imports.DeleteSourcePackage;
import com.catnib.poc.documentio.usecase.imports.GetSourcePackageTopology;
import com.catnib.poc.documentio.usecase.imports.ImportSourcePackage;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * gRPC adapter for document-io import/export orchestration.
 *
 * <p>OKP2 activates source-package import/read/delete behavior while leaving export RPCs reserved
 * for later OKPs.
 */
@Component
public class DocumentIoGrpcHandler extends DocumentIoServiceGrpc.DocumentIoServiceImplBase {

  static final String FOUNDATION_ONLY_DESCRIPTION =
      "Document IO foundation contract only; import/export behavior is implemented in later OKPs.";

  private static final Logger log = LoggerFactory.getLogger(DocumentIoGrpcHandler.class);

  private final ImportSourcePackage importSourcePackage;
  private final GetSourcePackageTopology getSourcePackageTopology;
  private final DeleteSourcePackage deleteSourcePackage;

  public DocumentIoGrpcHandler(
      ImportSourcePackage importSourcePackage,
      GetSourcePackageTopology getSourcePackageTopology,
      DeleteSourcePackage deleteSourcePackage) {
    this.importSourcePackage = importSourcePackage;
    this.getSourcePackageTopology = getSourcePackageTopology;
    this.deleteSourcePackage = deleteSourcePackage;
  }

  @Override
  public void importSourcePackage(
      ImportSourcePackageRequest request,
      StreamObserver<ImportSourcePackageResponse> responseObserver) {
    handle(responseObserver, () -> importSourcePackage.execute(request));
  }

  @Override
  public void getSourcePackageTopology(
      GetSourcePackageTopologyRequest request,
      StreamObserver<GetSourcePackageTopologyResponse> responseObserver) {
    handle(responseObserver, () -> getSourcePackageTopology.execute(request));
  }

  @Override
  public void deleteSourcePackage(
      DeleteSourcePackageRequest request,
      StreamObserver<DeleteSourcePackageResponse> responseObserver) {
    handle(responseObserver, () -> deleteSourcePackage.execute(request));
  }

  @Override
  public void generateExportArtifact(
      GenerateExportArtifactRequest request,
      StreamObserver<GenerateExportArtifactResponse> responseObserver) {
    rejectAsFoundationOnly(
        "GenerateExportArtifact", request.getTenantId(), request.getUserId(), responseObserver);
  }

  @Override
  public void getExportArtifact(
      GetExportArtifactRequest request,
      StreamObserver<GetExportArtifactResponse> responseObserver) {
    rejectAsFoundationOnly(
        "GetExportArtifact", request.getTenantId(), request.getUserId(), responseObserver);
  }

  private <T> void handle(
      StreamObserver<T> responseObserver, java.util.function.Supplier<T> action) {
    try {
      responseObserver.onNext(action.get());
      responseObserver.onCompleted();
    } catch (RuntimeException e) {
      log.warn("Document IO gRPC request failed", e);
      responseObserver.onError(e);
    }
  }

  private void rejectAsFoundationOnly(
      String operation,
      String requestTenantId,
      String requestUserId,
      StreamObserver<?> responseObserver) {
    log.info(
        "Document IO foundation-only handler invoked for {} (request tenant={} user={})",
        operation,
        requestTenantId,
        requestUserId);
    responseObserver.onError(
        Status.UNIMPLEMENTED.withDescription(FOUNDATION_ONLY_DESCRIPTION).asRuntimeException());
  }
}
