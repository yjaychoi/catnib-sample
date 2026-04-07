package com.catnib.poc.editor.usecase.document;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.domain.document.DocumentRepository.DocumentActiveState;
import com.catnib.poc.editor.domain.document.DocumentSpecifications;
import com.catnib.poc.editor.dto.document.DocumentSummary;
import com.catnib.poc.editor.dto.document.DocumentWorkflowRootSummary;
import com.catnib.poc.editor.dto.document.ListDocumentsQuery;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.pagination.PageOf;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Lists project-owned documents with Catnib-style offset pagination. */
@Service
@Transactional(readOnly = true)
public class ListDocuments {

  private final DocumentAccessSupport documentAccessSupport;
  private final DocumentRepository documentRepository;

  public ListDocuments(
      DocumentAccessSupport documentAccessSupport, DocumentRepository documentRepository) {
    this.documentAccessSupport = documentAccessSupport;
    this.documentRepository = documentRepository;
  }

  public PageOf<DocumentSummary> execute(UUID projectId, ListDocumentsQuery query) {
    documentAccessSupport.requireProject(projectId, ResourceAction.READ);

    Specification<Document> spec =
        DocumentSpecifications.projectIdEquals(projectId)
            .and(DocumentSpecifications.nameContains(query.search()));

    Sort sort = buildSort(query.effectiveSort(), query.effectiveDir());
    int offset = query.effectiveOffset();
    int limit = query.effectiveLimit();
    int pageNumber = offset / limit;
    int remainder = offset % limit;

    Pageable pageable = PageRequest.of(pageNumber, limit + remainder, sort);
    Page<Document> page = documentRepository.findAll(spec, pageable);
    var documents = page.getContent().stream().skip(remainder).limit(limit).toList();

    Map<UUID, DocumentActiveState> activeStates =
        documentRepository.findActiveStatesByDocumentIds(
            documents.stream().map(Document::getId).toList());
    Map<UUID, java.util.List<DocumentWorkflowRootSummary>> workflowRoots =
        documentRepository
            .findWorkflowRootsByDocumentIds(documents.stream().map(Document::getId).toList())
            .entrySet()
            .stream()
            .collect(
                java.util.stream.Collectors.toMap(
                    Map.Entry::getKey,
                    entry ->
                        entry.getValue().stream()
                            .map(DocumentWorkflowRootSummary::fromRoot)
                            .toList()));

    var items =
        documents.stream()
            .map(
                document -> {
                  DocumentActiveState activeState = activeStates.get(document.getId());
                  if (activeState == null) {
                    throw new IllegalStateException(
                        "Document " + document.getId() + " is missing active source branch state");
                  }
                  return DocumentSummary.from(
                      document,
                      activeState,
                      workflowRoots.getOrDefault(document.getId(), java.util.List.of()));
                })
            .toList();

    return PageOf.from(offset, limit, page.getTotalElements(), items);
  }

  private Sort buildSort(
      ListDocumentsQuery.DocumentSortField sortField,
      com.catnib.poc.platform.pagination.SortDirection dir) {
    Sort.Direction direction = dir.toSpring();
    return Sort.by(direction, sortField.fieldName()).and(Sort.by(direction, "id"));
  }
}
