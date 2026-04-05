package com.catnib.poc.editor.domain.document;

import com.catnib.poc.editor.domain.document.query.DocumentSegmentListCriteria;
import com.catnib.poc.editor.domain.document.query.DocumentSegmentListItem;
import com.catnib.poc.editor.domain.document.query.DocumentSegmentMatchCriteria;
import com.catnib.poc.platform.pagination.MatchedIndices;
import com.catnib.poc.platform.pagination.PageOf;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
  record DocumentBootstrapSlot(UUID reinsertionSlotId, String sourcePlainText, String stringId) {
    public DocumentBootstrapSlot {
      sourcePlainText = sourcePlainText.trim();
      stringId = stringId.trim();
    }
  }

  /** IDs of the initial editor-owned branch and segmentation created during import bootstrap. */
  record DocumentBootstrapResult(
      UUID sourceBranchId, UUID activeSegmentationId, int segmentCount) {}

  /** Active source-branch/segmentation state for one imported document. */
  record DocumentActiveState(UUID sourceBranchId, UUID activeSegmentationId, long segmentCount) {}

  /** Context used to validate path-scoped segment requests. */
  record DocumentSegmentContext(UUID documentId, UUID segmentationId, UUID segmentId) {}

  /** Returns active source-branch state for a document when present. */
  Optional<DocumentActiveState> findActiveState(UUID documentId);

  /** Returns active source-branch state for the provided documents keyed by document ID. */
  Map<UUID, DocumentActiveState> findActiveStatesByDocumentIds(Collection<UUID> documentIds);

  /** Lists document segments for one document/segmentation pair with offset pagination. */
  PageOf<DocumentSegmentListItem> listSegments(
      UUID documentId, UUID segmentationId, DocumentSegmentListCriteria criteria);

  /** Returns indices of matching segments within the full or filtered document result set. */
  MatchedIndices matchSegmentIndices(
      UUID documentId, UUID segmentationId, DocumentSegmentMatchCriteria criteria);

  /** Validates that a segment belongs to the requested document/segmentation tuple. */
  Optional<DocumentSegmentContext> findSegmentContext(
      UUID documentId, UUID segmentationId, UUID segmentId);

  /** Returns true when the requested segmentation belongs to the given document. */
  boolean segmentationBelongsToDocument(UUID documentId, UUID segmentationId);
}
