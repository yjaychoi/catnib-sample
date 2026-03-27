package com.catnib.poc.platform.storage.transfer;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Blob transfer operation type represented by a descriptor.")
public enum BlobTransferKind {
  DOWNLOAD,
  UPLOAD,
  MULTIPART_CREATE,
  MULTIPART_UPLOAD_PART,
  MULTIPART_COMPLETE,
  MULTIPART_ABORT
}
