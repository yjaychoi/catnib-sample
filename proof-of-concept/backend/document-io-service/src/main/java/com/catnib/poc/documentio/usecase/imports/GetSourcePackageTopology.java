package com.catnib.poc.documentio.usecase.imports;

import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyRequest;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyResponse;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads the persisted IO-owned topology for a source package. */
@Service
public class GetSourcePackageTopology {

  private final DocumentIoStore documentIoStore;

  public GetSourcePackageTopology(DocumentIoStore documentIoStore) {
    this.documentIoStore = documentIoStore;
  }

  @Transactional(readOnly = true)
  public GetSourcePackageTopologyResponse execute(GetSourcePackageTopologyRequest request) {
    return documentIoStore.loadTopology(
        parseUuid(request.getTenantId(), "tenant_id"),
        parseUuid(request.getSourcePackageId(), "source_package_id"));
  }

  private UUID parseUuid(String value, String field) {
    try {
      return UUID.fromString(value);
    } catch (IllegalArgumentException e) {
      throw new PublicBadRequestException("Invalid UUID for " + field, e);
    }
  }
}
