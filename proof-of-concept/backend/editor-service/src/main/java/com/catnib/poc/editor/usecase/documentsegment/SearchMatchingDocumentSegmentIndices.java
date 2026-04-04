package com.catnib.poc.editor.usecase.documentsegment;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.domain.document.query.DocumentSegmentMatchCriteria;
import com.catnib.poc.editor.dto.documentsegment.SearchDocumentSegmentMatchesQuery;
import com.catnib.poc.editor.usecase.document.DocumentAccessSupport;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.pagination.MatchedIndices;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Returns matching row indices for virtualized document-segment browsing. */
@Service
@Transactional(readOnly = true)
public class SearchMatchingDocumentSegmentIndices {

  private final DocumentAccessSupport documentAccessSupport;
  private final DocumentRepository documentRepository;

  public SearchMatchingDocumentSegmentIndices(
      DocumentAccessSupport documentAccessSupport, DocumentRepository documentRepository) {
    this.documentAccessSupport = documentAccessSupport;
    this.documentRepository = documentRepository;
  }

  public MatchedIndices execute(
      UUID projectId,
      UUID documentId,
      UUID segmentationId,
      SearchDocumentSegmentMatchesQuery query) {
    if (query.search() == null || query.search().isBlank()) {
      throw new PublicBadRequestException("search parameter is required");
    }

    var project = documentAccessSupport.requireProject(projectId, ResourceAction.READ);
    Document document = documentAccessSupport.requireProjectDocument(project, documentId);
    documentAccessSupport.requireSegmentation(document, segmentationId);

    return documentRepository.matchSegmentIndices(
        document.getId(),
        segmentationId,
        new DocumentSegmentMatchCriteria(
            query.search(),
            query.effectiveSearchMode(),
            query.filter(),
            query.effectiveFilterMode(),
            query.effectiveSort(),
            query.effectiveDir()));
  }
}
