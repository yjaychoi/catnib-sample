package com.catnib.poc.editor.usecase.blobtransfer;

import com.catnib.poc.editor.dto.blobtransfer.IssueMultipartPartCommand;
import com.catnib.poc.platform.SaasCondition;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.storage.model.BlobKey;
import com.catnib.poc.platform.storage.transfer.BlobTransferDescriptorResponse;
import java.net.URI;
import java.util.UUID;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Conditional(SaasCondition.class)
@Transactional(readOnly = true)
public class IssueMultipartPart {

  private final BlobTransferSupport support;
  private final MultipartBlobTransferSessionStore sessionStore;

  IssueMultipartPart(BlobTransferSupport support, MultipartBlobTransferSessionStore sessionStore) {
    this.support = support;
    this.sessionStore = sessionStore;
  }

  public BlobTransferDescriptorResponse execute(
      UUID projectId, IssueMultipartPartCommand command, URI publicBaseUri) {
    support.requireProject(projectId, ResourceAction.WRITE);
    support.requireMultipartUploadSupported();
    MultipartBlobTransferSession session =
        sessionStore.requireBoundSession(
            projectId, support.currentUserId(), command.sessionToken());
    var descriptor =
        support
            .blobTransferIssuer()
            .issueMultipartPart(
                BlobKey.of(session.blobKey()),
                session.requiredUploadId(),
                command.partNumber(),
                publicBaseUri);
    return new BlobTransferDescriptorResponse(descriptor, support.capabilities());
  }
}
