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
import org.jspecify.annotations.Nullable;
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

  /** Immutable workflow-root summary used by project-scoped document browse surfaces. */
  record DocumentWorkflowRoot(
      UUID stepId,
      String sourceLang,
      String targetLang,
      String status,
      boolean handoffComplete,
      boolean handoffReady,
      boolean exportReady,
      String readinessReason) {}

  /** Geometry and cached text for one editable segment row. */
  record DocumentSegmentGeometry(
      UUID segmentId,
      UUID segmentationId,
      UUID branchId,
      String language,
      String ruleProfileId,
      int ordinal,
      String stringId,
      String status,
      String sourceText,
      UUID startReinsertionSlotId,
      int startTokenOffset,
      UUID endReinsertionSlotId,
      int endTokenOffset) {}

  /** Mutation result for split/join/resegment operations that replace the active segmentation. */
  record DocumentSegmentationMutationResult(UUID branchId, UUID segmentationId) {}

  /** Persisted metadata for one immutable segmentation version. */
  record SegmentationVersionSnapshot(
      UUID segmentationId,
      UUID branchId,
      String language,
      String ownerScope,
      @Nullable UUID ownerStepId,
      @Nullable UUID parentSegmentationId) {}

  /** Split-specific result describing the new sibling rows. */
  record SplitDocumentSegmentResult(
      UUID branchId,
      UUID segmentationId,
      UUID replacedSegmentId,
      UUID leftSegmentId,
      UUID rightSegmentId,
      int leftEndOffset,
      int rightStartOffset) {}

  /** Join-specific result describing the merged row identity. */
  record JoinDocumentSegmentResult(
      UUID branchId, UUID segmentationId, UUID removedSegmentId, UUID mergedSegmentId) {}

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

  /** Returns workflow-root summaries for the provided documents keyed by document ID. */
  Map<UUID, List<DocumentWorkflowRoot>> findWorkflowRootsByDocumentIds(
      Collection<UUID> documentIds);

  /** Loads one immutable segmentation-version snapshot. */
  Optional<SegmentationVersionSnapshot> findSegmentationVersion(UUID segmentationId);

  /** Loads one editable segment row and its geometry for mutation validation. */
  Optional<DocumentSegmentGeometry> findSegmentGeometry(
      UUID documentId, UUID segmentationId, UUID segmentId);

  /** Creates a new active segmentation version by splitting the requested segment at one offset. */
  SplitDocumentSegmentResult splitSegment(
      UUID tenantId,
      UUID userId,
      UUID documentId,
      UUID segmentationId,
      UUID segmentId,
      int requestedSplitOffset,
      int leftEndOffset,
      int rightStartOffset,
      String leftStringId,
      String rightStringId);

  /** Creates a new step-owned segmentation version by splitting the current step source row. */
  SplitDocumentSegmentResult splitStepSegmentation(
      UUID tenantId,
      UUID userId,
      UUID ownerStepId,
      UUID documentId,
      UUID segmentationId,
      UUID segmentId,
      int requestedSplitOffset,
      int leftEndOffset,
      int rightStartOffset,
      String leftStringId,
      String rightStringId);

  /** Creates a new active segmentation version by joining one segment with its next sibling. */
  JoinDocumentSegmentResult joinSegmentWithNext(
      UUID tenantId,
      UUID userId,
      UUID documentId,
      UUID segmentationId,
      UUID segmentId,
      String mergedStringId);

  /** Creates a new step-owned segmentation version by joining the current step source row. */
  JoinDocumentSegmentResult joinStepSegmentationWithNext(
      UUID tenantId,
      UUID userId,
      UUID ownerStepId,
      UUID documentId,
      UUID segmentationId,
      UUID segmentId,
      String mergedStringId);

  /**
   * Rebuilds the active source segmentation for one document from persisted branch content only.
   */
  DocumentSegmentationMutationResult resegmentDocument(
      UUID tenantId, UUID userId, UUID documentId, UUID segmentationId);

  /** Creates a new step-owned segmentation version by resegmenting the current step source lane. */
  DocumentSegmentationMutationResult resegmentStepSegmentation(
      UUID tenantId, UUID userId, UUID ownerStepId, UUID documentId, UUID segmentationId);
}
