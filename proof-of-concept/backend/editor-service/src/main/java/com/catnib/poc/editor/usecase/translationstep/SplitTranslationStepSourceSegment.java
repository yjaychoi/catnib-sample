package com.catnib.poc.editor.usecase.translationstep;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.domain.document.DocumentSegmentStringIds;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.StepSnapshot;
import com.catnib.poc.editor.dto.documentsegment.SplitDocumentSegmentCommand;
import com.catnib.poc.editor.dto.documentsegment.SplitDocumentSegmentSummary;
import com.catnib.poc.editor.usecase.document.DocumentAccessSupport;
import com.catnib.poc.editor.usecase.documentsegment.DocumentSegmentationInteractionSupport;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.security.PrincipalContext;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Splits one step-owned source segment at a validated source-token boundary. */
@Service
@Transactional
public class SplitTranslationStepSourceSegment {

  private static final String COORDINATE_SPACE = "UNICODE_CODE_POINT_END_EXCLUSIVE";
  private static final String SOURCE_SEGMENTATION_MODE_STEP_OWNED = "STEP_OWNED";

  private final DocumentAccessSupport documentAccessSupport;
  private final DocumentRepository documentRepository;
  private final DocumentSegmentationInteractionSupport interactionSupport;
  private final TranslationStepRepository translationStepRepository;
  private final PrincipalContext principalContext;

  public SplitTranslationStepSourceSegment(
      DocumentAccessSupport documentAccessSupport,
      DocumentRepository documentRepository,
      DocumentSegmentationInteractionSupport interactionSupport,
      TranslationStepRepository translationStepRepository,
      PrincipalContext principalContext) {
    this.documentAccessSupport = documentAccessSupport;
    this.documentRepository = documentRepository;
    this.interactionSupport = interactionSupport;
    this.translationStepRepository = translationStepRepository;
    this.principalContext = principalContext;
  }

  public SplitDocumentSegmentSummary execute(
      UUID projectId,
      UUID documentId,
      UUID stepId,
      UUID segmentationId,
      UUID segmentId,
      SplitDocumentSegmentCommand command) {
    var project = documentAccessSupport.requireProject(projectId, ResourceAction.WRITE);
    Document document = documentAccessSupport.requireProjectDocument(project, documentId);
    StepSnapshot step =
        translationStepRepository
            .findStep(document.getId(), stepId)
            .orElseThrow(() -> new ResourceNotFoundException("Translation step", stepId));
    if (!step.sourceSegmentationId().equals(segmentationId)) {
      throw new ResourceNotFoundException("Segmentation", segmentationId);
    }

    var geometry =
        documentRepository
            .findSegmentGeometry(document.getId(), segmentationId, segmentId)
            .orElseThrow(() -> new ResourceNotFoundException("Segment", segmentId));
    if (!geometry.branchId().equals(step.sourceBranchId())) {
      throw new ResourceNotFoundException("Segment", segmentId);
    }
    boolean sourceLineageSplit =
        documentAccessSupport
            .requireActiveState(document)
            .sourceBranchId()
            .equals(step.sourceBranchId());
    var replacedRow =
        translationStepRepository.listRows(step.stepId()).stream()
            .filter(row -> row.sourceSegmentId().equals(segmentId))
            .findFirst()
            .orElseThrow(() -> new ResourceNotFoundException("Translation row", segmentId));
    var splitBoundary =
        interactionSupport.resolveSplitBoundary(
            geometry.sourceText(), command.afterSourceTokenId(), command.canonicalOffset());
    var result =
        documentRepository.splitStepSegmentation(
            project.getTenantId(),
            principalContext.userId(),
            step.stepId(),
            document.getId(),
            segmentationId,
            segmentId,
            splitBoundary.requestedOffset(),
            splitBoundary.leftEndOffset(),
            splitBoundary.rightStartOffset(),
            sourceLineageSplit
                ? DocumentSegmentStringIds.leftStringId(geometry, splitBoundary.leftEndOffset())
                : DocumentSegmentStringIds.leftLocalAliasStringId(
                    geometry, splitBoundary.leftEndOffset()),
            sourceLineageSplit
                ? DocumentSegmentStringIds.rightStringId(geometry, splitBoundary.rightStartOffset())
                : DocumentSegmentStringIds.rightLocalAliasStringId(
                    geometry, splitBoundary.rightStartOffset()));
    List<TranslationStepRepository.SourceSegmentSeed> currentSourceSegments =
        translationStepRepository.listSourceSegments(result.segmentationId());
    var leftSeed =
        currentSourceSegments.stream()
            .filter(segment -> segment.segmentId().equals(result.leftSegmentId()))
            .findFirst()
            .orElseThrow(() -> new ResourceNotFoundException("Segment", result.leftSegmentId()));
    var rightSeed =
        currentSourceSegments.stream()
            .filter(segment -> segment.segmentId().equals(result.rightSegmentId()))
            .findFirst()
            .orElseThrow(() -> new ResourceNotFoundException("Segment", result.rightSegmentId()));
    int replacedSourceLength =
        replacedRow.sourceText().codePointCount(0, replacedRow.sourceText().length());
    int leftSourceLength = leftSeed.sourceText().codePointCount(0, leftSeed.sourceText().length());
    int rightSourceLength =
        rightSeed.sourceText().codePointCount(0, rightSeed.sourceText().length());
    int rightSourceStartOffset = replacedSourceLength - rightSourceLength;
    List<TranslationStepRepository.StepRowMembershipSnapshot> leftMemberships =
        sourceLineageSplit ? List.of() : membershipsForSplitChild(replacedRow, 0, leftSourceLength);
    List<TranslationStepRepository.StepRowMembershipSnapshot> rightMemberships =
        sourceLineageSplit
            ? List.of()
            : membershipsForSplitChild(replacedRow, rightSourceStartOffset, replacedSourceLength);
    translationStepRepository.rebindStepToSegmentationWithCarryPlan(
        project.getTenantId(),
        principalContext.userId(),
        step.stepId(),
        step.sourceBranchId(),
        result.segmentationId(),
        SOURCE_SEGMENTATION_MODE_STEP_OWNED,
        currentSourceSegments,
        Map.of(
            result.leftSegmentId(),
            new TranslationStepRepository.StepRowCarryForward(
                replacedRow.targetText(), null, true, null, leftMemberships),
            result.rightSegmentId(),
            new TranslationStepRepository.StepRowCarryForward(
                replacedRow.targetText(), null, true, null, rightMemberships)));
    translationStepRepository.syncStepTargetBranchProjection(
        project.getTenantId(), principalContext.userId(), step.stepId());
    translationStepRepository.markDownstreamStepsStale(
        project.getTenantId(), principalContext.userId(), step.targetBranchId(), step.stepId());

    return new SplitDocumentSegmentSummary(
        result.branchId(),
        result.segmentationId(),
        result.replacedSegmentId(),
        result.leftSegmentId(),
        result.rightSegmentId(),
        result.leftEndOffset(),
        result.rightStartOffset(),
        COORDINATE_SPACE,
        List.of(),
        0);
  }

  private List<TranslationStepRepository.StepRowMembershipSnapshot> membershipsForSplitChild(
      TranslationStepRepository.StepRowSnapshot replacedRow,
      int childStartOffset,
      int childEndOffset) {
    List<TranslationStepRepository.StepRowMembershipSnapshot> matches = new java.util.ArrayList<>();
    int searchStartCharIndex = 0;
    int ordinal = 1;
    for (TranslationStepRepository.StepRowMembershipSnapshot membership :
        replacedRow.memberships()) {
      String spanText =
          sliceByCodePoints(
              membership.sourceText(),
              membership.sourceSliceStartOffset(),
              membership.sourceSliceEndOffset());
      if (spanText.isEmpty()) {
        continue;
      }
      int spanStartCharIndex = replacedRow.sourceText().indexOf(spanText, searchStartCharIndex);
      if (spanStartCharIndex < 0) {
        throw new IllegalStateException(
            "Could not locate split membership source span in row " + replacedRow.stringId());
      }
      int spanStart = replacedRow.sourceText().codePointCount(0, spanStartCharIndex);
      int spanEnd = spanStart + codePointLength(spanText);
      int overlapStart = Math.max(childStartOffset, spanStart);
      int overlapEnd = Math.min(childEndOffset, spanEnd);
      if (overlapStart < overlapEnd) {
        int relativeStart = overlapStart - spanStart;
        int relativeEnd = overlapEnd - spanStart;
        matches.add(
            new TranslationStepRepository.StepRowMembershipSnapshot(
                membership.componentId(),
                ordinal++,
                membership.reinsertionSlotId(),
                membership.baseStringId(),
                membership.lineageStartOffset(),
                membership.lineageEndOffset(),
                membership.sourceSliceStartOffset() + relativeStart,
                membership.sourceSliceStartOffset() + relativeEnd,
                membership.sourceText(),
                membership.sourceFingerprint(),
                membership.targetSliceStartOffset(),
                membership.targetSliceEndOffset()));
      }
      searchStartCharIndex = spanStartCharIndex + spanText.length();
    }
    return matches.isEmpty() ? List.of() : List.copyOf(matches);
  }

  private String sliceByCodePoints(String value, int startOffset, int endOffset) {
    int length = value.codePointCount(0, value.length());
    int safeStart = Math.max(0, Math.min(startOffset, length));
    int safeEnd = Math.max(safeStart, Math.min(endOffset, length));
    int beginIndex = value.offsetByCodePoints(0, safeStart);
    int endIndex = value.offsetByCodePoints(0, safeEnd);
    return value.substring(beginIndex, endIndex);
  }

  private int codePointLength(String value) {
    return value.codePointCount(0, value.length());
  }
}
