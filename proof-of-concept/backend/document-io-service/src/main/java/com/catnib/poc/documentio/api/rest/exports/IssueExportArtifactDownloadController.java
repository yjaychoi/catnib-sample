package com.catnib.poc.documentio.api.rest.exports;

import com.catnib.poc.documentio.usecase.exports.IssueExportArtifactDownload;
import com.catnib.poc.platform.security.RequireReadScope;
import com.catnib.poc.platform.storage.transfer.BlobTransferDescriptorResponse;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

@DocumentExportRestController
public class IssueExportArtifactDownloadController {

  private final IssueExportArtifactDownload issueExportArtifactDownload;

  IssueExportArtifactDownloadController(IssueExportArtifactDownload issueExportArtifactDownload) {
    this.issueExportArtifactDownload = issueExportArtifactDownload;
  }

  @PostMapping("/{exportArtifactId}/download")
  @RequireReadScope
  BlobTransferDescriptorResponse issue(
      @PathVariable UUID projectId,
      @PathVariable UUID documentId,
      @PathVariable UUID stepId,
      @PathVariable UUID exportArtifactId) {
    return issueExportArtifactDownload.execute(
        projectId,
        documentId,
        stepId,
        exportArtifactId,
        DocumentExportControllerSupport.currentPublicBaseUri());
  }
}
