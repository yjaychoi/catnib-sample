package com.catnib.poc.editor.usecase.translationstep;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.domain.document.DocumentSegmentStringIds;
import com.catnib.poc.editor.domain.document.DocumentSourceTokenCodec;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.SourceSegmentSeed;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository.StepSnapshot;
import com.catnib.poc.editor.dto.documentsegment.JoinDocumentSegmentSummary;
import com.catnib.poc.editor.usecase.document.DocumentAccessSupport;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.security.PrincipalContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Joins one step-owned source segment with its immediate next sibling. */
@Service
@Transactional
public class JoinTranslationStepSourceSegmentWithNext {

  private static final String SOURCE_SEGMENTATION_MODE_STEP_OWNED = "STEP_OWNED";

  private final DocumentAccessSupport documentAccessSupport;
  private final DocumentRepository documentRepository;
  private final TranslationStepRepository translationStepRepository;
  private final PrincipalContext principalContext;

  public JoinTranslationStepSourceSegmentWithNext(
      DocumentAccessSupport documentAccessSupport,
      DocumentRepository documentRepository,
      TranslationStepRepository translationStepRepository,
      PrincipalContext principalContext) {
    this.documentAccessSupport = documentAccessSupport;
    this.documentRepository = documentRepository;
    this.translationStepRepository = translationStepRepository;
    this.principalContext = principalContext;
  }

  public JoinDocumentSegmentSummary execute(
      UUID projectId, UUID documentId, UUID stepId, UUID segmentationId, UUID segmentId) {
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
    boolean sourceLineageJoin =
        documentAccessSupport
            .requireActiveState(document)
            .sourceBranchId()
            .equals(step.sourceBranchId());
    List<TranslationStepRepository.SourceSegmentSeed> currentSourceSegments =
        translationStepRepository.listSourceSegments(segmentationId);
    int currentIndex = -1;
    for (int index = 0; index < currentSourceSegments.size(); index += 1) {
      if (currentSourceSegments.get(index).segmentId().toString().equals(segmentId.toString())) {
        currentIndex = index;
        break;
      }
    }
    if (currentIndex < 0 || currentIndex >= currentSourceSegments.size() - 1) {
      throw new ResourceNotFoundException("Segment", segmentId);
    }
    var currentSeed = currentSourceSegments.get(currentIndex);
    var nextSeed = currentSourceSegments.get(currentIndex + 1);
    Map<UUID, TranslationStepRepository.StepRowSnapshot> rowsBySourceSegmentId =
        translationStepRepository.listRows(step.stepId()).stream()
            .collect(
                java.util.stream.Collectors.toMap(
                    TranslationStepRepository.StepRowSnapshot::sourceSegmentId, row -> row));
    var currentRow = rowsBySourceSegmentId.get(currentSeed.segmentId());
    var nextRow = rowsBySourceSegmentId.get(nextSeed.segmentId());
    if (currentRow == null || nextRow == null) {
      throw new ResourceNotFoundException("Translation row", segmentId);
    }
    var result =
        documentRepository.joinStepSegmentationWithNext(
            project.getTenantId(),
            principalContext.userId(),
            step.stepId(),
            document.getId(),
            segmentationId,
            segmentId,
            sourceLineageJoin
                ? DocumentSegmentStringIds.mergedStringId(
                    currentSeed.stringId(),
                    currentSeed.startReinsertionSlotId(),
                    currentSeed.startTokenOffset(),
                    nextSeed.stringId(),
                    nextSeed.endReinsertionSlotId(),
                    nextSeed.endTokenOffset(),
                    currentSourceSegments.stream()
                        .map(
                            segment ->
                                new DocumentSegmentStringIds.SegmentSpan(
                                    segment.stringId(),
                                    segment.startReinsertionSlotId(),
                                    segment.startTokenOffset(),
                                    segment.endReinsertionSlotId(),
                                    segment.endTokenOffset()))
                        .toList())
                : DocumentSegmentStringIds.mergedLocalAliasStringId(
                    currentSeed.stringId(),
                    currentSeed.startTokenOffset(),
                    nextSeed.stringId(),
                    nextSeed.endTokenOffset()));
    List<TranslationStepRepository.SourceSegmentSeed> reboundSourceSegments =
        translationStepRepository.listSourceSegments(result.segmentationId());
    SourceSegmentSeed mergedSeed =
        reboundSourceSegments.stream()
            .filter(segment -> segment.segmentId().equals(result.mergedSegmentId()))
            .findFirst()
            .orElseThrow(() -> new ResourceNotFoundException("Segment", result.mergedSegmentId()));
    String joinedTargetText =
        joinedTargetText(
            currentSeed, nextSeed, mergedSeed, currentRow.targetText(), nextRow.targetText());
    List<TranslationStepRepository.StepRowMembershipSnapshot> carriedMemberships =
        sourceLineageJoin ? List.of() : joinedMemberships(currentRow, nextRow, joinedTargetText);
    translationStepRepository.rebindStepToSegmentationWithCarryPlan(
        project.getTenantId(),
        principalContext.userId(),
        step.stepId(),
        step.sourceBranchId(),
        result.segmentationId(),
        SOURCE_SEGMENTATION_MODE_STEP_OWNED,
        reboundSourceSegments,
        Map.of(
            result.mergedSegmentId(),
            new TranslationStepRepository.StepRowCarryForward(
                joinedTargetText, null, true, null, carriedMemberships)));
    translationStepRepository.syncStepTargetBranchProjection(
        project.getTenantId(), principalContext.userId(), step.stepId());
    translationStepRepository.markDownstreamStepsStale(
        project.getTenantId(), principalContext.userId(), step.targetBranchId(), step.stepId());

    return new JoinDocumentSegmentSummary(
        result.branchId(),
        result.segmentationId(),
        result.removedSegmentId(),
        result.mergedSegmentId(),
        List.of(),
        0);
  }

  private String joinedTargetText(
      SourceSegmentSeed currentSeed,
      SourceSegmentSeed nextSeed,
      SourceSegmentSeed mergedSeed,
      String currentTargetText,
      String nextTargetText) {
    if (currentTargetText.isEmpty() && nextTargetText.isEmpty()) {
      return "";
    }
    if (!currentTargetText.isEmpty() && currentTargetText.equals(nextTargetText)) {
      return currentTargetText;
    }
    String boundaryText =
        DocumentSourceTokenCodec.joinableBoundaryText(
                mergedSeed.sourceText(),
                currentSeed.endTokenOffset() - mergedSeed.startTokenOffset(),
                nextSeed.startTokenOffset() - mergedSeed.startTokenOffset())
            .orElse("");
    StringBuilder joined = new StringBuilder(currentTargetText);
    if (!currentTargetText.isEmpty()
        && !nextTargetText.isEmpty()
        && shouldInsertBoundaryText(currentTargetText, nextTargetText, boundaryText)) {
      joined.append(boundaryText);
    }
    joined.append(nextTargetText);
    return joined.toString();
  }

  private boolean shouldInsertBoundaryText(
      String leftTargetText, String rightTargetText, String boundaryText) {
    if (boundaryText.isEmpty()) {
      return false;
    }
    return !endsWithJoinableBoundaryToken(leftTargetText)
        && !startsWithJoinableBoundaryToken(rightTargetText);
  }

  private List<TranslationStepRepository.StepRowMembershipSnapshot> joinedMemberships(
      TranslationStepRepository.StepRowSnapshot currentRow,
      TranslationStepRepository.StepRowSnapshot nextRow,
      String joinedTargetText) {
    int currentTargetLength = codePointLength(currentRow.targetText());
    int joinedTargetLength = codePointLength(joinedTargetText);
    List<TranslationStepRepository.StepRowMembershipSnapshot> memberships = new ArrayList<>();
    int ordinal = 1;
    for (var membership : currentRow.memberships()) {
      memberships.add(
          new TranslationStepRepository.StepRowMembershipSnapshot(
              membership.componentId(),
              ordinal++,
              membership.reinsertionSlotId(),
              membership.baseStringId(),
              membership.lineageStartOffset(),
              membership.lineageEndOffset(),
              membership.sourceSliceStartOffset(),
              membership.sourceSliceEndOffset(),
              membership.sourceText(),
              membership.sourceFingerprint(),
              membership.targetSliceStartOffset(),
              membership.targetSliceEndOffset()));
    }
    for (var membership : nextRow.memberships()) {
      memberships.add(
          new TranslationStepRepository.StepRowMembershipSnapshot(
              membership.componentId(),
              ordinal++,
              membership.reinsertionSlotId(),
              membership.baseStringId(),
              membership.lineageStartOffset(),
              membership.lineageEndOffset(),
              membership.sourceSliceStartOffset(),
              membership.sourceSliceEndOffset(),
              membership.sourceText(),
              membership.sourceFingerprint(),
              currentTargetLength + membership.targetSliceStartOffset(),
              Math.min(
                  joinedTargetLength, currentTargetLength + membership.targetSliceEndOffset())));
    }
    return List.copyOf(memberships);
  }

  private int codePointLength(String value) {
    return value.codePointCount(0, value.length());
  }

  private boolean endsWithJoinableBoundaryToken(String text) {
    List<com.catnib.poc.editor.domain.document.DocumentSourceToken> tokens =
        DocumentSourceTokenCodec.tokenize(text);
    if (tokens.isEmpty()) {
      return false;
    }
    String value = tokens.getLast().value();
    return value.codePoints().allMatch(Character::isWhitespace)
        || DocumentSourceTokenCodec.isExplicitLinebreakPlaceholderToken(value);
  }

  private boolean startsWithJoinableBoundaryToken(String text) {
    List<com.catnib.poc.editor.domain.document.DocumentSourceToken> tokens =
        DocumentSourceTokenCodec.tokenize(text);
    if (tokens.isEmpty()) {
      return false;
    }
    String value = tokens.getFirst().value();
    return value.codePoints().allMatch(Character::isWhitespace)
        || DocumentSourceTokenCodec.isExplicitLinebreakPlaceholderToken(value);
  }
}
