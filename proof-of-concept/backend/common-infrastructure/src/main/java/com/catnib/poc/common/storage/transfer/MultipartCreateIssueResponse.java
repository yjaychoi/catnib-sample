package com.catnib.poc.common.storage.transfer;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Objects;

@Schema(description = "Issued multipart-create descriptor and opaque session token.")
public record MultipartCreateIssueResponse(
    @Schema(description = "Descriptor the client should execute to create the multipart upload.")
        BlobTransferDescriptor descriptor,
    @Schema(description = "Runtime capability flags for follow-up blob operations.")
        BlobTransferCapabilities capabilities,
    @Schema(
            description =
                "Opaque server-bound session token used for subsequent multipart bind/part/complete/abort issuance.")
        String sessionToken) {

  public MultipartCreateIssueResponse {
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
