package com.catnib.poc.platform.storage.transfer;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(
    description =
        "Client-side transport/auth requirement for executing the returned transfer descriptor.")
public enum BlobTransferAuthRequirement {
  NONE,
  DESKTOP_SESSION
}
