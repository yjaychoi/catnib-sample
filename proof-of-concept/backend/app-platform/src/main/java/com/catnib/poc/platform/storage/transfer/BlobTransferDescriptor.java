package com.catnib.poc.platform.storage.transfer;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

@Schema(
    description =
        "Transport descriptor describing exactly how a client should execute a blob transfer HTTP request. This schema captures executable request details, not storage-provider internals.")
public record BlobTransferDescriptor(
    @Schema(description = "High-level transfer operation represented by this transport descriptor.")
        BlobTransferKind kind,
    @Schema(description = "HTTP method the client must use when executing the descriptor.")
        BlobTransferHttpMethod method,
    @Schema(description = "Absolute request URL the client should execute.") String url,
    @Schema(
            description =
                "Required HTTP request headers. Header values are normalized to single strings for transport execution.")
        Map<String, String> headers,
    @Schema(description = "Descriptor expiry timestamp, if one exists for this runtime.")
        @Nullable Instant expiresAt,
    @Schema(
            description =
                "True when the backend/runtime enforces the expiry timestamp instead of treating it as advisory metadata only.")
        boolean expirationEnforced,
    @Schema(
            description =
                "True when the request can be executed as-is by a plain browser request without extra programmatic transport handling.")
        boolean browserExecutable,
    @Schema(description = "Additional transport or auth requirement for executing the descriptor.")
        BlobTransferAuthRequirement authRequirement,
    @Schema(
            description =
                "Base64-encoded request payload that must be sent exactly when present (for example multipart completion XML).")
        @Nullable String payloadBase64,
    @Schema(
            description =
                "HTTP response headers the client should capture for follow-up control-plane work.")
        List<String> responseHeadersToCapture) {

  public BlobTransferDescriptor {
    BlobTransferKind requiredKind = Objects.requireNonNull(kind, "kind must not be null");
    BlobTransferHttpMethod requiredMethod =
        Objects.requireNonNull(method, "method must not be null");
    String requiredUrl = Objects.requireNonNull(url, "url must not be null");
    BlobTransferAuthRequirement requiredAuthRequirement =
        Objects.requireNonNull(authRequirement, "authRequirement must not be null");
    Map<String, String> normalizedHeaders =
        headers == null ? Map.of() : Map.copyOf(new LinkedHashMap<>(headers));
    List<String> normalizedResponseHeaders =
        responseHeadersToCapture == null ? List.of() : List.copyOf(responseHeadersToCapture);

    kind = requiredKind;
    method = requiredMethod;
    url = requiredUrl;
    authRequirement = requiredAuthRequirement;
    headers = normalizedHeaders;
    responseHeadersToCapture = normalizedResponseHeaders;
  }
}
