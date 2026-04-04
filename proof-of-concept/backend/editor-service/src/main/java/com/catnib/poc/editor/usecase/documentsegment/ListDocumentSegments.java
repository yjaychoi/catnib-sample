package com.catnib.poc.editor.usecase.documentsegment;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.domain.document.query.DocumentSegmentListCriteria;
import com.catnib.poc.editor.dto.documentsegment.DocumentSegmentSummary;
import com.catnib.poc.editor.dto.documentsegment.ListDocumentSegmentsQuery;
import com.catnib.poc.editor.usecase.document.DocumentAccessSupport;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.pagination.PageOf;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Lists document segments with explicit pagination/filter semantics for virtualized browsing. */
@Service
@Transactional(readOnly = true)
public class ListDocumentSegments {

  private final DocumentAccessSupport documentAccessSupport;
  private final DocumentRepository documentRepository;

  public ListDocumentSegments(
      DocumentAccessSupport documentAccessSupport, DocumentRepository documentRepository) {
    this.documentAccessSupport = documentAccessSupport;
    this.documentRepository = documentRepository;
  }

  public PageOf<DocumentSegmentSummary> execute(
      UUID projectId, UUID documentId, UUID segmentationId, ListDocumentSegmentsQuery query) {
    var project = documentAccessSupport.requireProject(projectId, ResourceAction.READ);
    Document document = documentAccessSupport.requireProjectDocument(project, documentId);
    documentAccessSupport.requireSegmentation(document, segmentationId);

    var page =
        documentRepository.listSegments(
            document.getId(),
            segmentationId,
            new DocumentSegmentListCriteria(
                query.effectiveOffset(),
                query.effectiveLimit(),
                query.effectiveSort(),
                query.effectiveDir(),
                query.filter(),
                query.effectiveFilterMode()));

    return PageOf.from(
        page.offset(),
        page.limit(),
        page.total(),
        page.items().stream().map(DocumentSegmentSummary::fromQueryItem).toList());
  }
}
