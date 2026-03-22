package com.catnib.poc.editor.usecase.blobtransfer;

import com.catnib.poc.common.authz.ResourceAction;
import com.catnib.poc.common.exception.ResourceNotFoundException;
import com.catnib.poc.common.security.PrincipalContext;
import com.catnib.poc.common.storage.model.BlobKey;
import com.catnib.poc.common.storage.transfer.BlobTransferExecutionStrategy;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.usecase.authz.CheckResourceAccess;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Shared project/blob support for editor-owned transfer issuance use cases. */
@Service
class BlobTransferSupport {

  private final ProjectRepository projectRepository;
  private final CheckResourceAccess checkResourceAccess;
  private final PrincipalContext principalContext;
  private final BlobTransferExecutionStrategy executionStrategy;
  private final MultipartBlobTransferSessionStore multipartSessionStore;

  BlobTransferSupport(
      ProjectRepository projectRepository,
      CheckResourceAccess checkResourceAccess,
      PrincipalContext principalContext,
      BlobTransferExecutionStrategy executionStrategy,
      MultipartBlobTransferSessionStore multipartSessionStore) {
    this.projectRepository = projectRepository;
    this.checkResourceAccess = checkResourceAccess;
    this.principalContext = principalContext;
    this.executionStrategy = executionStrategy;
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

  BlobTransferExecutionStrategy executionStrategy() {
    return executionStrategy;
  }

  com.catnib.poc.common.storage.transfer.BlobTransferCapabilities capabilities() {
    return new com.catnib.poc.common.storage.transfer.BlobTransferCapabilities(
        executionStrategy.capabilities().multipartUploadSupported()
            && multipartSessionStore.supported());
  }
}
