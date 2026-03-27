package com.catnib.poc.editor.usecase.blobtransfer;

import com.catnib.poc.editor.dto.blobtransfer.IssueMultipartCreateCommand;
import com.catnib.poc.platform.SaasCondition;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.storage.model.BlobKey;
import com.catnib.poc.platform.storage.transfer.MultipartCreateDescriptorResponse;
import java.net.URI;
import java.util.UUID;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Conditional(SaasCondition.class)
@Transactional
public class IssueMultipartCreate {

  private final BlobTransferSupport support;
  private final MultipartBlobTransferSessionStore sessionStore;

  IssueMultipartCreate(
      BlobTransferSupport support, MultipartBlobTransferSessionStore sessionStore) {
    this.support = support;
    this.sessionStore = sessionStore;
  }

  public MultipartCreateDescriptorResponse execute(
      UUID projectId, IssueMultipartCreateCommand command, URI publicBaseUri) {
    var project = support.requireProject(projectId, ResourceAction.WRITE);
    support.requireMultipartUploadSupported();
    BlobKey blobKey = support.blobKey(project, command.blobPath());
    String sessionToken =
        sessionStore.createPendingSession(
            project, support.currentUserId(), blobKey, command.contentType());
    var descriptor =
        support
            .blobTransferIssuer()
            .issueMultipartCreate(blobKey, command.contentType(), publicBaseUri);
    return new MultipartCreateDescriptorResponse(descriptor, support.capabilities(), sessionToken);
  }
}
