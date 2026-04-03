package com.catnib.poc.documentio.api.grpc.documentio;

import com.catnib.poc.contracts.documentio.DocumentIoServiceGrpc;
import com.catnib.poc.contracts.documentio.GenerateExportArtifactRequest;
import com.catnib.poc.contracts.documentio.GenerateExportArtifactResponse;
import com.catnib.poc.contracts.documentio.GetExportArtifactRequest;
import com.catnib.poc.contracts.documentio.GetExportArtifactResponse;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyRequest;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyResponse;
import com.catnib.poc.contracts.documentio.ImportSourcePackageRequest;
import com.catnib.poc.contracts.documentio.ImportSourcePackageResponse;
import com.catnib.poc.platform.security.PrincipalContext;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * gRPC adapter for the document-io orchestration foundation.
 *
 * <p>OKP1 reserves the stable wire contract and validates caller context. Real source-package
 * import/export behavior intentionally lands in later OKPs.
 */
@Component
public class DocumentIoGrpcHandler extends DocumentIoServiceGrpc.DocumentIoServiceImplBase {

  static final String FOUNDATION_ONLY_DESCRIPTION =
      "Document IO foundation contract only; import/export behavior is implemented in later OKPs.";

  private static final Logger log = LoggerFactory.getLogger(DocumentIoGrpcHandler.class);

  private final PrincipalContext principalContext;

  public DocumentIoGrpcHandler(PrincipalContext principalContext) {
    this.principalContext = principalContext;
  }

  @Override
  public void importSourcePackage(
      ImportSourcePackageRequest request,
      StreamObserver<ImportSourcePackageResponse> responseObserver) {
    rejectAsFoundationOnly(
        "ImportSourcePackage", request.getTenantId(), request.getUserId(), responseObserver);
  }

  @Override
  public void getSourcePackageTopology(
      GetSourcePackageTopologyRequest request,
      StreamObserver<GetSourcePackageTopologyResponse> responseObserver) {
    rejectAsFoundationOnly(
        "GetSourcePackageTopology", request.getTenantId(), request.getUserId(), responseObserver);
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

  private void rejectAsFoundationOnly(
      String operation,
      String requestTenantId,
      String requestUserId,
      StreamObserver<?> responseObserver) {
    UUID contextTenant = principalContext.tenantId();
    UUID contextUser = principalContext.userId();
    log.info(
        "Document IO foundation-only handler invoked for {} under tenant={} user={} (request tenant={} user={})",
        operation,
        contextTenant,
        contextUser,
        requestTenantId,
        requestUserId);
    responseObserver.onError(
        Status.UNIMPLEMENTED.withDescription(FOUNDATION_ONLY_DESCRIPTION).asRuntimeException());
  }
}
