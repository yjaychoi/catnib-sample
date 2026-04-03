package com.catnib.poc.documentio.usecase.imports;

import com.catnib.poc.documentio.dto.imports.IssueDocumentImportUploadCommand;
import com.catnib.poc.platform.storage.model.BlobKey;
import com.catnib.poc.platform.storage.transfer.BlobTransferDescriptor;
import com.catnib.poc.platform.storage.transfer.BlobTransferDescriptorResponse;
import java.net.URI;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class IssueDocumentImportUpload {

  private final DocumentImportUploadSupport support;

  public IssueDocumentImportUpload(DocumentImportUploadSupport support) {
    this.support = support;
  }

  public BlobTransferDescriptorResponse execute(
      UUID projectId, IssueDocumentImportUploadCommand command, URI publicBaseUri) {
    support.requireProjectWriteAccess(projectId);
    BlobKey blobKey = support.blobKey(projectId, command.blobPath());
    BlobTransferDescriptor descriptor =
        support
            .blobTransferIssuer()
            .issueUpload(blobKey, command.contentType(), command.contentLength(), publicBaseUri);
    return new BlobTransferDescriptorResponse(descriptor, support.capabilities());
  }
}
