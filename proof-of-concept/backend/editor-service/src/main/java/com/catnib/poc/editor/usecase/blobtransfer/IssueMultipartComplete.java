package com.catnib.poc.editor.usecase.blobtransfer;

import com.catnib.poc.common.authz.ResourceAction;
import com.catnib.poc.common.storage.model.BlobKey;
import com.catnib.poc.common.storage.model.PartETag;
import com.catnib.poc.common.storage.transfer.BlobTransferDescriptorResponse;
import com.catnib.poc.editor.dto.blobtransfer.IssueMultipartCompleteCommand;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class IssueMultipartComplete {

  private final BlobTransferSupport support;
  private final MultipartBlobTransferSessionStore sessionStore;

  IssueMultipartComplete(
      BlobTransferSupport support, MultipartBlobTransferSessionStore sessionStore) {
    this.support = support;
    this.sessionStore = sessionStore;
  }

  public BlobTransferDescriptorResponse execute(
      UUID projectId, IssueMultipartCompleteCommand command, URI publicBaseUri) {
    support.requireProject(projectId, ResourceAction.WRITE);
    MultipartBlobTransferSession session =
        sessionStore.requireBoundSession(
            projectId, support.currentUserId(), command.sessionToken());
    List<PartETag> parts =
        command.parts().stream().map(part -> new PartETag(part.partNumber(), part.etag())).toList();
    var descriptor =
        support
            .blobTransferIssuer()
            .issueMultipartComplete(
                BlobKey.of(session.blobKey()), session.requiredUploadId(), parts, publicBaseUri);
    return new BlobTransferDescriptorResponse(descriptor, support.capabilities());
  }
}
