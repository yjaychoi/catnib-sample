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
import com.catnib.poc.documentio.usecase.exports.GenerateExportArtifact;
import com.catnib.poc.documentio.usecase.exports.GetExportArtifact;
import com.catnib.poc.documentio.usecase.imports.DeleteSourcePackage;
import com.catnib.poc.documentio.usecase.imports.GetSourcePackageTopology;
import com.catnib.poc.documentio.usecase.imports.ImportSourcePackage;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * gRPC adapter for document-io import/export orchestration.
 *
 * <p>Import, source-package topology, and export-artifact flows are all implemented on this
 * boundary. Public editor routes still own workflow readiness and step-level handoff orchestration.
 */
@Component
public class DocumentIoGrpcHandler extends DocumentIoServiceGrpc.DocumentIoServiceImplBase {

  private static final Logger log = LoggerFactory.getLogger(DocumentIoGrpcHandler.class);

  private final ImportSourcePackage importSourcePackage;
  private final GetSourcePackageTopology getSourcePackageTopology;
  private final DeleteSourcePackage deleteSourcePackage;
  private final GenerateExportArtifact generateExportArtifact;
  private final GetExportArtifact getExportArtifact;

  public DocumentIoGrpcHandler(
      ImportSourcePackage importSourcePackage,
      GetSourcePackageTopology getSourcePackageTopology,
      DeleteSourcePackage deleteSourcePackage,
      GenerateExportArtifact generateExportArtifact,
      GetExportArtifact getExportArtifact) {
    this.importSourcePackage = importSourcePackage;
    this.getSourcePackageTopology = getSourcePackageTopology;
    this.deleteSourcePackage = deleteSourcePackage;
    this.generateExportArtifact = generateExportArtifact;
    this.getExportArtifact = getExportArtifact;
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
    handle(responseObserver, () -> generateExportArtifact.execute(request));
  }

  @Override
  public void getExportArtifact(
      GetExportArtifactRequest request,
      StreamObserver<GetExportArtifactResponse> responseObserver) {
    handle(responseObserver, () -> getExportArtifact.execute(request));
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
}
