package com.catnib.poc.editor.domain.document;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.NoRepositoryBean;

/**
 * Repository for {@link Document} persistence operations.
 *
 * <p>Extends {@link JpaSpecificationExecutor} to support dynamic queries via {@link
 * DocumentSpecifications}.
 */
@NoRepositoryBean
public interface DocumentRepository
    extends JpaRepository<Document, UUID>, JpaSpecificationExecutor<Document> {

  /** Persists editor-owned branch and segmentation bootstrap rows for an imported document. */
  DocumentBootstrapResult bootstrapImportedDocument(
      UUID tenantId, UUID userId, Document document, DocumentBootstrapData bootstrapData);

  /** Transport-neutral bootstrap input derived from document-io source-package topology. */
  record DocumentBootstrapData(String sourceLang, List<DocumentBootstrapSlot> reinsertionSlots) {
    public DocumentBootstrapData {
      sourceLang = sourceLang.trim();
      reinsertionSlots = List.copyOf(reinsertionSlots);
    }
  }

  /** Reinsertion-slot bootstrap input for one source row. */
  record DocumentBootstrapSlot(UUID reinsertionSlotId, String sourcePlainText) {
    public DocumentBootstrapSlot {
      sourcePlainText = sourcePlainText.trim();
    }
  }

  /** IDs of the initial editor-owned branch and segmentation created during import bootstrap. */
  record DocumentBootstrapResult(
      UUID sourceBranchId, UUID activeSegmentationId, int segmentCount) {}
}
