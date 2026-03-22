package com.catnib.poc.editor.usecase.blobtransfer;

import com.catnib.poc.common.authz.ResourceAction;
import com.catnib.poc.common.storage.transfer.BlobTransferIssueResponse;
import com.catnib.poc.editor.dto.blobtransfer.IssueBlobUploadCommand;
import java.net.URI;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class IssueBlobUpload {

  private final BlobTransferSupport support;

  IssueBlobUpload(BlobTransferSupport support) {
    this.support = support;
  }

  public BlobTransferIssueResponse execute(
      UUID projectId, IssueBlobUploadCommand command, URI publicBaseUri) {
    var project = support.requireProject(projectId, ResourceAction.WRITE);
    var descriptor =
        support
            .executionStrategy()
            .issueUpload(
                support.blobKey(project, command.blobPath()),
                command.contentType(),
                command.contentLength(),
                publicBaseUri);
    return new BlobTransferIssueResponse(descriptor, support.capabilities());
  }
}
