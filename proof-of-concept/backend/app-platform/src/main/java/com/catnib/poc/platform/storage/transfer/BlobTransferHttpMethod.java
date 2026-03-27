package com.catnib.poc.platform.storage.transfer;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "HTTP method used to execute a blob transfer descriptor.")
public enum BlobTransferHttpMethod {
  GET,
  HEAD,
  PUT,
  POST,
  DELETE
}
