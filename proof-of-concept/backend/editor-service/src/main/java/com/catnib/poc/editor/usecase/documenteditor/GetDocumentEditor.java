package com.catnib.poc.editor.usecase.documenteditor;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.domain.document.DocumentRepository.DocumentActiveState;
import com.catnib.poc.editor.domain.document.query.DocumentSegmentListCriteria;
import com.catnib.poc.editor.domain.document.query.DocumentSegmentSortField;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.dto.document.DocumentSummary;
import com.catnib.poc.editor.dto.document.DocumentWorkflowRootSummary;
import com.catnib.poc.editor.dto.documenteditor.DocumentEditorBootstrap;
import com.catnib.poc.editor.dto.documenteditor.DocumentReferenceDataSummary;
import com.catnib.poc.editor.dto.documenteditor.DocumentSegmentationSummary;
import com.catnib.poc.editor.dto.documenteditor.DocumentSourceBranchSummary;
import com.catnib.poc.editor.dto.documentsegment.DocumentSegmentSummary;
import com.catnib.poc.editor.dto.translationstep.TranslationStepSummary;
import com.catnib.poc.editor.usecase.document.DocumentAccessSupport;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.pagination.PageOf;
import com.catnib.poc.platform.pagination.SortDirection;
import com.catnib.poc.platform.search.SearchMode;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Loads the stable backend bootstrap payload for the document editor shell. */
@Service
@Transactional(readOnly = true)
public class GetDocumentEditor {

  private static final int INITIAL_SEGMENT_PAGE_LIMIT = 50;

  private final DocumentAccessSupport documentAccessSupport;
  private final DocumentRepository documentRepository;
  private final TranslationStepRepository translationStepRepository;

  public GetDocumentEditor(
      DocumentAccessSupport documentAccessSupport,
      DocumentRepository documentRepository,
      TranslationStepRepository translationStepRepository) {
    this.documentAccessSupport = documentAccessSupport;
    this.documentRepository = documentRepository;
    this.translationStepRepository = translationStepRepository;
  }

  public DocumentEditorBootstrap execute(UUID projectId, UUID documentId) {
    var project = documentAccessSupport.requireProject(projectId, ResourceAction.READ);
    Document document = documentAccessSupport.requireProjectDocument(project, documentId);
    DocumentActiveState activeState = documentAccessSupport.requireActiveState(document);

    PageOf<DocumentSegmentSummary> initialPage =
        PageOf.from(
            0,
            INITIAL_SEGMENT_PAGE_LIMIT,
            activeState.segmentCount(),
            documentRepository
                .listSegments(
                    document.getId(),
                    activeState.activeSegmentationId(),
                    new DocumentSegmentListCriteria(
                        0,
                        INITIAL_SEGMENT_PAGE_LIMIT,
                        DocumentSegmentSortField.ORDINAL,
                        SortDirection.ASC,
                        null,
                        SearchMode.SUBSTRING_IC))
                .items()
                .stream()
                .map(DocumentSegmentSummary::fromQueryItem)
                .toList());

    return new DocumentEditorBootstrap(
        DocumentSummary.from(
            document,
            activeState,
            translationStepRepository.listSteps(document.getId()).stream()
                .map(
                    step ->
                        new DocumentWorkflowRootSummary(
                            step.stepId(),
                            step.sourceLang(),
                            step.targetLang(),
                            step.status(),
                            "MATERIALIZED".equalsIgnoreCase(step.status())))
                .toList()),
        DocumentReferenceDataSummary.empty(),
        new DocumentSourceBranchSummary(
            activeState.sourceBranchId(),
            document.getId(),
            document.getSourceLang(),
            "SOURCE",
            activeState.activeSegmentationId()),
        new DocumentSegmentationSummary(
            activeState.activeSegmentationId(),
            activeState.sourceBranchId(),
            document.getSourceLang(),
            "import:slot-bootstrap",
            activeState.segmentCount()),
        translationStepRepository.listSteps(document.getId()).stream()
            .map(TranslationStepSummary::fromSnapshot)
            .toList(),
        initialPage);
  }
}
