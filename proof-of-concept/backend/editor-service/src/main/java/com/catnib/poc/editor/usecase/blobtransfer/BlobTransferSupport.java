package com.catnib.poc.editor.usecase.blobtransfer;

import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.usecase.authz.CheckResourceAccess;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.security.PrincipalContext;
import com.catnib.poc.platform.storage.model.BlobKey;
import com.catnib.poc.platform.storage.transfer.BlobTransferCapabilities;
import com.catnib.poc.platform.storage.transfer.BlobTransferIssuer;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Shared project/blob support for editor-owned transfer issuance use cases. */
@Service
class BlobTransferSupport {

  private final ProjectRepository projectRepository;
  private final CheckResourceAccess checkResourceAccess;
  private final PrincipalContext principalContext;
  private final BlobTransferIssuer blobTransferIssuer;
  private final MultipartBlobTransferSessionStore multipartSessionStore;

  BlobTransferSupport(
      ProjectRepository projectRepository,
      CheckResourceAccess checkResourceAccess,
      PrincipalContext principalContext,
      BlobTransferIssuer blobTransferIssuer,
      MultipartBlobTransferSessionStore multipartSessionStore) {
    this.projectRepository = projectRepository;
    this.checkResourceAccess = checkResourceAccess;
    this.principalContext = principalContext;
    this.blobTransferIssuer = blobTransferIssuer;
    this.multipartSessionStore = multipartSessionStore;
  }

  Project requireProject(UUID projectId, ResourceAction action) {
    Project project =
        projectRepository
            .findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));
    checkResourceAccess.requireProjectAccess(project, action);
    return project;
  }

  BlobKey blobKey(Project project, String blobPath) {
    return BlobKey.of(
        "tenants/" + project.getTenantId() + "/projects/" + project.getId() + "/blobs/" + blobPath);
  }

  UUID currentUserId() {
    return principalContext.userId();
  }

  BlobTransferIssuer blobTransferIssuer() {
    return blobTransferIssuer;
  }

  BlobTransferCapabilities capabilities() {
    return new BlobTransferCapabilities(
        blobTransferIssuer.capabilities().multipartUploadSupported()
            && multipartSessionStore.supported());
  }

  void requireMultipartUploadSupported() {
    if (!capabilities().multipartUploadSupported()) {
      throw new PublicBadRequestException("Multipart uploads are not supported for this runtime");
    }
  }
}
