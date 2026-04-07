package com.catnib.poc.editor.usecase.documentsegment;

import com.catnib.poc.editor.domain.document.DocumentRepository.DocumentSegmentGeometry;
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
class DocumentSegmentationInteractionSupport {

  record ImpactSummary(List<UUID> affectedStepIds, int staleTranslationCount) {}

  private final TranslationStepRepository translationStepRepository;

  DocumentSegmentationInteractionSupport(TranslationStepRepository translationStepRepository) {
    this.translationStepRepository = translationStepRepository;
  }

  int resolveSplitOffset(
      String sourceText, String afterSourceTokenId, @Nullable Integer canonicalOffset) {
    int tokenOffset;
    try {
      tokenOffset = DocumentSourceTokenCodec.tokenEndOffset(afterSourceTokenId);
    } catch (IllegalArgumentException e) {
      throw new PublicBadRequestException(
          e.getMessage() != null ? e.getMessage() : "Invalid source token id");
    }

    boolean validBoundary =
        DocumentSourceTokenCodec.tokenize(sourceText).stream()
            .anyMatch(token -> token.endOffset() == tokenOffset);
    if (!validBoundary) {
      throw new PublicBadRequestException("Split token does not align to a valid source boundary");
    }
    if (canonicalOffset != null && canonicalOffset.intValue() != tokenOffset) {
      throw new PublicBadRequestException("canonicalOffset did not match the selected split token");
    }
    return tokenOffset;
  }

  String leftStringId(DocumentSegmentGeometry geometry, int splitOffset) {
    return derivedStringId(
        geometry.stringId(),
        geometry.startTokenOffset(),
        geometry.startTokenOffset() + splitOffset);
  }

  String rightStringId(DocumentSegmentGeometry geometry, int splitOffset) {
    return derivedStringId(
        geometry.stringId(), geometry.startTokenOffset() + splitOffset, geometry.endTokenOffset());
  }

  String mergedStringId(DocumentSegmentGeometry current) {
    return baseStringId(current.stringId());
  }

  @Transactional(readOnly = true)
  ImpactSummary impactSummary(UUID documentId, UUID branchId) {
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

  private static String derivedStringId(String sourceStringId, int startOffset, int endOffset) {
    String base = baseStringId(sourceStringId);
    return base + "[" + startOffset + ":" + endOffset + "]";
  }

  private static String baseStringId(String value) {
    return value.replaceFirst("\\[\\d+:\\d+\\]$", "");
  }
}
