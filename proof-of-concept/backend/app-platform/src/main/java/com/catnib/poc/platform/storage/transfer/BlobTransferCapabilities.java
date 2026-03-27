package com.catnib.poc.platform.storage.transfer;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Capability flags for the current runtime's blob transfer contract.")
public record BlobTransferCapabilities(
    @Schema(
            description =
                "True when multipart upload issuance is supported for this runtime and control-plane path.")
        boolean multipartUploadSupported) {}
