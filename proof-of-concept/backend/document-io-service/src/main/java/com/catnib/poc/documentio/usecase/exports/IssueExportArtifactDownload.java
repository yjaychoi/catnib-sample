package com.catnib.poc.documentio.usecase.exports;

import com.catnib.poc.documentio.usecase.imports.DocumentIoStore;
import com.catnib.poc.platform.storage.transfer.BlobTransferDescriptor;
import com.catnib.poc.platform.storage.transfer.BlobTransferDescriptorResponse;
import java.net.URI;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Issues a download descriptor for a previously generated export artifact. */
@Service
public class IssueExportArtifactDownload {

  private final ExportArtifactDownloadSupport support;
  private final DocumentIoStore documentIoStore;

  public IssueExportArtifactDownload(
      ExportArtifactDownloadSupport support, DocumentIoStore documentIoStore) {
    this.support = support;
    this.documentIoStore = documentIoStore;
  }

  public BlobTransferDescriptorResponse execute(
      UUID projectId, UUID documentId, UUID stepId, UUID exportArtifactId, URI publicBaseUri) {
    support.requireDocumentReadAccess(documentId);
    var artifact =
        documentIoStore.requireScopedExportArtifact(
            support.tenantId(), projectId, documentId, stepId, exportArtifactId);
    BlobTransferDescriptor descriptor =
        support
            .blobTransferIssuer()
            .issueDownload(support.blobKey(artifact.blobKey()), publicBaseUri);
    return new BlobTransferDescriptorResponse(descriptor, support.capabilities());
  }
}
