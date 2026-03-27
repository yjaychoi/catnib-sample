package com.catnib.poc.desktop.storage.transfer;

import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.storage.model.BlobKey;
import com.catnib.poc.platform.storage.model.PartETag;
import com.catnib.poc.platform.storage.transfer.BlobTransferAuthRequirement;
import com.catnib.poc.platform.storage.transfer.BlobTransferCapabilities;
import com.catnib.poc.platform.storage.transfer.BlobTransferDescriptor;
import com.catnib.poc.platform.storage.transfer.BlobTransferHttpMethod;
import com.catnib.poc.platform.storage.transfer.BlobTransferIssuer;
import com.catnib.poc.platform.storage.transfer.BlobTransferKind;
import com.catnib.poc.platform.storage.transfer.BlobTransferProperties;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Service;

/**
 * Mints executable desktop transport descriptors for filesystem-backed blob execution endpoints.
 *
 * <p>This component issues transport descriptors for the hidden desktop `/blobs/**` execution
 * surface. It does not expose a storage API contract.
 */
@Service
@Conditional(DesktopCondition.class)
public class DesktopBlobTransferIssuer implements BlobTransferIssuer {

  private static final BlobTransferCapabilities CAPABILITIES = new BlobTransferCapabilities(false);

  private final BlobTransferProperties properties;

  public DesktopBlobTransferIssuer(BlobTransferProperties properties) {
    this.properties = properties;
  }

  @Override
  public BlobTransferCapabilities capabilities() {
    return CAPABILITIES;
  }

  @Override
  public BlobTransferDescriptor issueDownload(BlobKey key, @Nullable URI publicBaseUri) {
    return descriptorFor(
        BlobTransferKind.DOWNLOAD,
        BlobTransferHttpMethod.GET,
        key,
        publicBaseUri,
        java.util.Map.of(),
        List.of());
  }

  @Override
  public BlobTransferDescriptor issueUpload(
      BlobKey key, String contentType, long contentLength, @Nullable URI publicBaseUri) {
    return descriptorFor(
        BlobTransferKind.UPLOAD,
        BlobTransferHttpMethod.PUT,
        key,
        publicBaseUri,
        java.util.Map.of(
            "Content-Type", contentType, "Content-Length", Long.toString(contentLength)),
        List.of());
  }

  @Override
  public BlobTransferDescriptor issueMultipartCreate(
      BlobKey key, String contentType, @Nullable URI publicBaseUri) {
    throw new IllegalArgumentException("Multipart uploads are not supported on desktop");
  }

  @Override
  public BlobTransferDescriptor issueMultipartPart(
      BlobKey key, String uploadId, int partNumber, @Nullable URI publicBaseUri) {
    throw new IllegalArgumentException("Multipart uploads are not supported on desktop");
  }

  @Override
  public BlobTransferDescriptor issueMultipartComplete(
      BlobKey key, String uploadId, List<PartETag> parts, @Nullable URI publicBaseUri) {
    throw new IllegalArgumentException("Multipart uploads are not supported on desktop");
  }

  @Override
  public BlobTransferDescriptor issueMultipartAbort(
      BlobKey key, String uploadId, @Nullable URI publicBaseUri) {
    throw new IllegalArgumentException("Multipart uploads are not supported on desktop");
  }

  private BlobTransferDescriptor descriptorFor(
      BlobTransferKind kind,
      BlobTransferHttpMethod method,
      BlobKey key,
      @Nullable URI publicBaseUri,
      java.util.Map<String, String> headers,
      List<String> responseHeaders) {
    if (publicBaseUri == null) {
      throw new IllegalArgumentException(
          "Desktop blob transfer issuance requires a public base URI");
    }

    String base = publicBaseUri.toString();
    if (base.endsWith("/")) {
      base = base.substring(0, base.length() - 1);
    }

    URI transferUri = URI.create(base + "/blobs/" + DesktopBlobTransferPathCodec.encode(key));
    return new BlobTransferDescriptor(
        kind,
        method,
        transferUri.toString(),
        headers,
        Instant.now().plus(properties.resolvedDescriptorTtl()),
        false,
        false,
        BlobTransferAuthRequirement.DESKTOP_SESSION,
        null,
        responseHeaders);
  }
}
