package com.catnib.poc.common.storage.transfer;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Objects;

@Schema(description = "Issued descriptor for a single blob transfer operation.")
public record BlobTransferIssueResponse(
    @Schema(description = "Executable transfer descriptor.") BlobTransferDescriptor descriptor,
    @Schema(description = "Runtime capability flags for follow-up blob operations.")
        BlobTransferCapabilities capabilities) {

  public BlobTransferIssueResponse {
    BlobTransferDescriptor requiredDescriptor =
        Objects.requireNonNull(descriptor, "descriptor must not be null");
    BlobTransferCapabilities requiredCapabilities =
        Objects.requireNonNull(capabilities, "capabilities must not be null");
    descriptor = requiredDescriptor;
    capabilities = requiredCapabilities;
  }
}
