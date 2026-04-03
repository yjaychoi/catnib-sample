package com.catnib.poc.documentio.usecase.imports;

import com.catnib.poc.contracts.authz.AccessResponse;
import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import com.catnib.poc.contracts.authz.ResourceAction;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.security.PrincipalContext;
import com.catnib.poc.platform.storage.model.BlobKey;
import com.catnib.poc.platform.storage.transfer.BlobTransferCapabilities;
import com.catnib.poc.platform.storage.transfer.BlobTransferIssuer;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

@Service
class DocumentImportUploadSupport {

  private final PrincipalContext principalContext;
  private final Function<ResourceAccessRequest, AccessResponse> editorAuthorizationCheck;
  private final BlobTransferIssuer blobTransferIssuer;

  DocumentImportUploadSupport(
      PrincipalContext principalContext,
      @Qualifier("documentIoEditorAuthorizationCheck")
          Function<ResourceAccessRequest, AccessResponse> editorAuthorizationCheck,
      BlobTransferIssuer blobTransferIssuer) {
    this.principalContext = principalContext;
    this.editorAuthorizationCheck = editorAuthorizationCheck;
    this.blobTransferIssuer = blobTransferIssuer;
  }

  void requireProjectWriteAccess(UUID projectId) {
    UUID tenantId = principalContext.tenantId();
    UUID userId = principalContext.userId();
    AccessResponse response =
        editorAuthorizationCheck.apply(
            ResourceAccessRequest.newBuilder()
                .setTenantId(tenantId.toString())
                .setUserId(userId.toString())
                .setResourceId(projectId.toString())
                .setAction(ResourceAction.WRITE)
                .setResourceTypeEnum(ResourceType.PROJECT.toProto())
                .build());
    if (!response.getAllowed()) {
      throw new AccessDeniedException(
          response.getReason().isBlank() ? "Forbidden" : response.getReason());
    }
  }

  BlobKey blobKey(UUID projectId, String blobPath) {
    return BlobKey.of(
        "tenants/"
            + principalContext.tenantId()
            + "/projects/"
            + projectId
            + "/imports/"
            + blobPath);
  }

  BlobTransferIssuer blobTransferIssuer() {
    return blobTransferIssuer;
  }

  BlobTransferCapabilities capabilities() {
    return blobTransferIssuer.capabilities();
  }
}
