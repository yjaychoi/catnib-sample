package com.catnib.poc.platform.storage.transfer;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Objects;

@Schema(
    description =
        "Transport-oriented response describing how a client should execute one blob transfer request.")
public record BlobTransferDescriptorResponse(
    @Schema(description = "Executable transport descriptor.") BlobTransferDescriptor descriptor,
    @Schema(description = "Runtime capability flags for follow-up transfer issuance.")
        BlobTransferCapabilities capabilities) {

  public BlobTransferDescriptorResponse {
    BlobTransferDescriptor requiredDescriptor =
        Objects.requireNonNull(descriptor, "descriptor must not be null");
    BlobTransferCapabilities requiredCapabilities =
        Objects.requireNonNull(capabilities, "capabilities must not be null");
    descriptor = requiredDescriptor;
    capabilities = requiredCapabilities;
  }
}
