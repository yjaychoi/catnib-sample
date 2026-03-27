package com.catnib.poc.platform.storage.transfer;

import com.catnib.poc.platform.storage.model.BlobKey;
import com.catnib.poc.platform.storage.model.PartETag;
import java.net.URI;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Shared runtime-specific issuer for executable blob transfer descriptors.
 *
 * <p>This is the shared descriptor-issuance seam used by service-owned control planes. It is
 * intentionally separate from {@code BlobStore}, which remains a backend-internal storage SPI and
 * must not regain client-facing transfer issuance responsibilities.
 */
public interface BlobTransferIssuer {

  BlobTransferCapabilities capabilities();

  BlobTransferDescriptor issueDownload(BlobKey key, @Nullable URI publicBaseUri);

  BlobTransferDescriptor issueUpload(
      BlobKey key, String contentType, long contentLength, @Nullable URI publicBaseUri);

  BlobTransferDescriptor issueMultipartCreate(
      BlobKey key, String contentType, @Nullable URI publicBaseUri);

  BlobTransferDescriptor issueMultipartPart(
      BlobKey key, String uploadId, int partNumber, @Nullable URI publicBaseUri);

  BlobTransferDescriptor issueMultipartComplete(
      BlobKey key, String uploadId, List<PartETag> parts, @Nullable URI publicBaseUri);

  BlobTransferDescriptor issueMultipartAbort(
      BlobKey key, String uploadId, @Nullable URI publicBaseUri);
}
