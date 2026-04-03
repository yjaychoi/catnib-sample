package com.catnib.poc.documentio.usecase.imports;

import com.catnib.poc.contracts.documentio.DeleteSourcePackageRequest;
import com.catnib.poc.contracts.documentio.DeleteSourcePackageResponse;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.storage.BlobStore;
import com.catnib.poc.platform.storage.model.BlobKey;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Deletes a persisted source package and its staged source blob. */
@Service
public class DeleteSourcePackage {

  private final DocumentIoStore documentIoStore;
  private final BlobStore blobStore;

  public DeleteSourcePackage(DocumentIoStore documentIoStore, BlobStore blobStore) {
    this.documentIoStore = documentIoStore;
    this.blobStore = blobStore;
  }

  @Transactional
  public DeleteSourcePackageResponse execute(DeleteSourcePackageRequest request) {
    UUID tenantId = parseUuid(request.getTenantId(), "tenant_id");
    UUID sourcePackageId = parseUuid(request.getSourcePackageId(), "source_package_id");
    String sourceBlobKey = documentIoStore.deleteSourcePackage(tenantId, sourcePackageId);
    blobStore.delete(BlobKey.of(sourceBlobKey));
    return DeleteSourcePackageResponse.newBuilder()
        .setSourcePackageId(sourcePackageId.toString())
        .build();
  }

  private UUID parseUuid(String value, String field) {
    try {
      return UUID.fromString(value);
    } catch (IllegalArgumentException e) {
      throw new PublicBadRequestException("Invalid UUID for " + field, e);
    }
  }
}
