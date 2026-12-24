package com.catnib.poc.editor.usecase.documentsegment;

import com.catnib.poc.editor.domain.document.DocumentSourceToken;
import com.catnib.poc.editor.domain.document.DocumentSourceTokenCodec;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Shared validation and downstream-impact helpers for document segmentation mutations. */
@Service
public class DocumentSegmentationInteractionSupport {

  public record ImpactSummary(List<UUID> affectedStepIds, int staleTranslationCount) {}

  public record SplitBoundary(int requestedOffset, int leftEndOffset, int rightStartOffset) {}

  private final TranslationStepRepository translationStepRepository;

  DocumentSegmentationInteractionSupport(TranslationStepRepository translationStepRepository) {
    this.translationStepRepository = translationStepRepository;
  }

  public SplitBoundary resolveSplitBoundary(
      String sourceText, String afterSourceTokenId, @Nullable Integer canonicalOffset) {
    DocumentSourceToken token =
        DocumentSourceTokenCodec.findToken(sourceText, afterSourceTokenId)
            .orElseThrow(
                () ->
                    new PublicBadRequestException(
                        "Invalid source token id: " + afterSourceTokenId));
    int requestedOffset = token.endOffset();
    if (canonicalOffset != null && canonicalOffset.intValue() != requestedOffset) {
      throw new PublicBadRequestException("canonicalOffset did not match the selected split token");
    }

    int sourceLength = sourceText.codePointCount(0, sourceText.length());
    int leftEndOffset = requestedOffset;
    int rightStartOffset;
    if (DocumentSourceTokenCodec.isExplicitLinebreakPlaceholderToken(token.value())) {
      leftEndOffset = token.startOffset();
      rightStartOffset =
          DocumentSourceTokenCodec.consumeJoinableBoundaryEndOffset(
              sourceText, token.startOffset());
    } else {
      rightStartOffset =
          DocumentSourceTokenCodec.consumeJoinableBoundaryEndOffset(sourceText, requestedOffset);
    }

    if (leftEndOffset <= 0
        || rightStartOffset >= sourceLength
        || leftEndOffset > rightStartOffset) {
      throw new PublicBadRequestException("Split token does not align to a valid source boundary");
    }
    return new SplitBoundary(requestedOffset, leftEndOffset, rightStartOffset);
  }

  @Transactional(readOnly = true)
  public ImpactSummary impactSummary(UUID documentId, UUID branchId) {
    var affectedSteps =
        translationStepRepository.listSteps(documentId).stream()
            .filter(step -> step.sourceBranchId().equals(branchId))
            .toList();
    int staleTranslationCount =
        affectedSteps.stream()
            .mapToInt(
                step ->
                    (int)
                        translationStepRepository.listRows(step.stepId()).stream()
                            .filter(row -> "CONFIRMED".equalsIgnoreCase(row.status()))
                            .count())
            .sum();
    return new ImpactSummary(
        affectedSteps.stream().map(TranslationStepRepository.StepSnapshot::stepId).toList(),
        staleTranslationCount);
  }
}
