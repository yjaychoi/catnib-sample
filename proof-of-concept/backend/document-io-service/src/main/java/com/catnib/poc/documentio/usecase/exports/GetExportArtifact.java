package com.catnib.poc.documentio.usecase.exports;

import com.catnib.poc.contracts.documentio.GetExportArtifactRequest;
import com.catnib.poc.contracts.documentio.GetExportArtifactResponse;
import com.catnib.poc.documentio.usecase.imports.DocumentIoStore;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Loads metadata for a previously generated export artifact. */
@Service
public class GetExportArtifact {

  private final DocumentIoStore documentIoStore;

  public GetExportArtifact(DocumentIoStore documentIoStore) {
    this.documentIoStore = documentIoStore;
  }

  @Transactional(readOnly = true)
  public GetExportArtifactResponse execute(GetExportArtifactRequest request) {
    UUID tenantId = parseUuid(request.getTenantId(), "tenant_id");
    UUID exportArtifactId = parseUuid(request.getExportArtifactId(), "export_artifact_id");
    var artifact = documentIoStore.requireExportArtifact(tenantId, exportArtifactId);
    return GetExportArtifactResponse.newBuilder()
        .setExportArtifactId(artifact.exportArtifactId().toString())
        .setTargetLang(artifact.targetLang())
        .setFileName(artifact.fileName())
        .setBlobKey(artifact.blobKey())
        .setArtifactChecksum(artifact.artifactChecksum())
        .setArtifactSizeBytes(artifact.artifactSizeBytes())
        .build();
  }

  private UUID parseUuid(String value, String fieldName) {
    try {
      return UUID.fromString(value);
    } catch (IllegalArgumentException e) {
      throw new PublicBadRequestException("Invalid UUID for " + fieldName, e);
    }
  }
}
