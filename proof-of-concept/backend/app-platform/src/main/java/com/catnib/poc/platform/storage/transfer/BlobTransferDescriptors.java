package com.catnib.poc.platform.storage.transfer;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import software.amazon.awssdk.awscore.presigner.PresignedRequest;

/**
 * Shared descriptor assembly helpers used by public import/export transfer surfaces.
 *
 * <p>Editor-service and document-io-service both issue descriptor-based blob transfers, so the
 * helper must stay reusable across service boundaries rather than package-private to one issuer.
 */
public final class BlobTransferDescriptors {

  private BlobTransferDescriptors() {}

  public static BlobTransferDescriptor fromPresignedRequest(
      BlobTransferKind kind, PresignedRequest presignedRequest, List<String> responseHeaders) {
    @Nullable String payloadBase64 =
        presignedRequest
            .signedPayload()
            .map(payload -> Base64.getEncoder().encodeToString(payload.asByteArray()))
            .orElse(null);

    return new BlobTransferDescriptor(
        kind,
        BlobTransferHttpMethod.valueOf(presignedRequest.httpRequest().method().name()),
        presignedRequest.url().toString(),
        normalizeHeaders(presignedRequest.httpRequest().headers()),
        presignedRequest.expiration(),
        true,
        presignedRequest.isBrowserExecutable(),
        BlobTransferAuthRequirement.NONE,
        payloadBase64,
        responseHeaders);
  }

  public static BlobTransferDescriptor desktopHttpDescriptor(
      BlobTransferKind kind,
      BlobTransferHttpMethod method,
      URI url,
      Instant expiresAt,
      List<String> responseHeaders) {
    return new BlobTransferDescriptor(
        kind,
        method,
        url.toString(),
        Map.of(),
        expiresAt,
        false,
        false,
        BlobTransferAuthRequirement.DESKTOP_SESSION,
        null,
        responseHeaders);
  }

  public static String encodePathPreservingSegments(String rawPath) {
    return java.util.Arrays.stream(rawPath.split("/", -1))
        .map(
            segment ->
                org.springframework.web.util.UriUtils.encodePathSegment(
                    segment, StandardCharsets.UTF_8))
        .reduce((left, right) -> left + "/" + right)
        .orElse("");
  }

  public static String decodePathPreservingSegments(String encodedPath) {
    return java.util.Arrays.stream(encodedPath.split("/", -1))
        .map(
            segment ->
                org.springframework.web.util.UriUtils.decode(segment, StandardCharsets.UTF_8))
        .reduce((left, right) -> left + "/" + right)
        .orElse("");
  }

  private static Map<String, String> normalizeHeaders(Map<String, List<String>> rawHeaders) {
    if (rawHeaders.isEmpty()) {
      return Map.of();
    }

    Map<String, String> normalized = new LinkedHashMap<>();
    rawHeaders.forEach(
        (headerName, values) -> {
          if ("host".equals(headerName.toLowerCase(Locale.ROOT))
              || values == null
              || values.isEmpty()) {
            return;
          }
          normalized.put(headerName, String.join(", ", values));
        });
    return Map.copyOf(normalized);
  }
}
