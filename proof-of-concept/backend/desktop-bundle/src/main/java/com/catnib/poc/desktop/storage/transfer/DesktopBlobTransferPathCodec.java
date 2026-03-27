package com.catnib.poc.desktop.storage.transfer;

import com.catnib.poc.platform.storage.model.BlobKey;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.springframework.web.util.UriUtils;

/** Encodes and decodes desktop blob transport paths while preserving blob-key path segments. */
public final class DesktopBlobTransferPathCodec {

  private DesktopBlobTransferPathCodec() {}

  public static String encode(BlobKey key) {
    return joinSegments(
        Arrays.stream(key.value().split("/", -1))
            .map(segment -> UriUtils.encodePathSegment(segment, StandardCharsets.UTF_8)));
  }

  public static String extractDecodedKey(HttpServletRequest request) {
    String requestUri = request.getRequestURI();
    String contextPath = request.getContextPath();
    String prefix = contextPath + "/blobs/";
    if (requestUri.length() <= prefix.length()) {
      return "";
    }
    String encodedPath = requestUri.substring(prefix.length());
    return joinSegments(
        Arrays.stream(encodedPath.split("/", -1))
            .map(segment -> UriUtils.decode(segment, StandardCharsets.UTF_8)));
  }

  private static String joinSegments(java.util.stream.Stream<String> segments) {
    return segments.reduce((left, right) -> left + "/" + right).orElse("");
  }
}
