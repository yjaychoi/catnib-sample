package com.catnib.poc.editor.usecase.blobtransfer;

import com.catnib.poc.common.authz.ResourceAction;
import com.catnib.poc.common.storage.transfer.BlobTransferDescriptorResponse;
import com.catnib.poc.editor.dto.blobtransfer.IssueBlobDownloadCommand;
import java.net.URI;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class IssueBlobDownload {

  private final BlobTransferSupport support;

  IssueBlobDownload(BlobTransferSupport support) {
    this.support = support;
  }

  public BlobTransferDescriptorResponse execute(
      UUID projectId, IssueBlobDownloadCommand command, URI publicBaseUri) {
    var project = support.requireProject(projectId, ResourceAction.READ);
    var descriptor =
        support
            .blobTransferIssuer()
            .issueDownload(support.blobKey(project, command.blobPath()), publicBaseUri);
    return new BlobTransferDescriptorResponse(descriptor, support.capabilities());
  }
}
