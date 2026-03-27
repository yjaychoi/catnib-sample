package com.catnib.poc.platform.storage.transfer;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Objects;

@Schema(
    description =
        "Transport-oriented response describing how a client should create a multipart upload and continue issuance.")
public record MultipartCreateDescriptorResponse(
    @Schema(
            description =
                "Transport descriptor the client should execute to create the multipart upload.")
        BlobTransferDescriptor descriptor,
    @Schema(description = "Runtime capability flags for follow-up transfer issuance.")
        BlobTransferCapabilities capabilities,
    @Schema(
            description =
                "Opaque server-bound session token used for subsequent multipart bind/part/complete/abort issuance.")
        String sessionToken) {

  public MultipartCreateDescriptorResponse {
    BlobTransferDescriptor requiredDescriptor =
        Objects.requireNonNull(descriptor, "descriptor must not be null");
    BlobTransferCapabilities requiredCapabilities =
        Objects.requireNonNull(capabilities, "capabilities must not be null");
    String requiredSessionToken =
        Objects.requireNonNull(sessionToken, "sessionToken must not be null");
    descriptor = requiredDescriptor;
    capabilities = requiredCapabilities;
    sessionToken = requiredSessionToken;
  }
}
