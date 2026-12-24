package com.catnib.poc.editor.usecase.document;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.domain.document.DocumentRepository.DocumentActiveState;
import com.catnib.poc.editor.domain.document.DocumentRepository.DocumentSegmentContext;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.usecase.authz.CheckResourceAccess;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Shared path-scoping and authorization support for project-scoped document editor endpoints. */
@Service
public class DocumentAccessSupport {
  private static final String OWNER_SCOPE_BRANCH_HEAD = "BRANCH_HEAD";

  private final ProjectRepository projectRepository;
  private final DocumentRepository documentRepository;
  private final CheckResourceAccess checkResourceAccess;

  public DocumentAccessSupport(
      ProjectRepository projectRepository,
      DocumentRepository documentRepository,
      CheckResourceAccess checkResourceAccess) {
    this.projectRepository = projectRepository;
    this.documentRepository = documentRepository;
    this.checkResourceAccess = checkResourceAccess;
  }

  public Project requireProject(UUID projectId, ResourceAction action) {
    Project project =
        projectRepository
            .findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project", projectId));
    checkResourceAccess.requireProjectAccess(project, action);
    return project;
  }

  public Document requireProjectDocument(Project project, UUID documentId) {
    Document document =
        documentRepository
            .findById(documentId)
            .orElseThrow(() -> new ResourceNotFoundException("Document", documentId));
    if (!project.getId().equals(document.getProjectId())) {
      throw new ResourceNotFoundException("Document", documentId);
    }
    return document;
  }

  public DocumentActiveState requireActiveState(Document document) {
    return documentRepository
        .findActiveState(document.getId())
        .orElseThrow(
            () ->
                new IllegalStateException(
                    "Document " + document.getId() + " is missing active source branch state"));
  }

  public DocumentSegmentContext requireSegmentContext(
      Document document, UUID segmentationId, UUID segmentId) {
    return documentRepository
        .findSegmentContext(document.getId(), segmentationId, segmentId)
        .orElseThrow(() -> new ResourceNotFoundException("Segment", segmentId));
  }

  public void requireSegmentation(Document document, UUID segmentationId) {
    if (!documentRepository.segmentationBelongsToDocument(document.getId(), segmentationId)) {
      throw new ResourceNotFoundException("Segmentation", segmentationId);
    }
  }

  public void requireDocumentSourceLaneSegmentation(Document document, UUID segmentationId) {
    requireSegmentation(document, segmentationId);
    DocumentActiveState activeState = requireActiveState(document);
    DocumentRepository.SegmentationVersionSnapshot segmentation =
        documentRepository
            .findSegmentationVersion(segmentationId)
            .orElseThrow(() -> new ResourceNotFoundException("Segmentation", segmentationId));
    if (!OWNER_SCOPE_BRANCH_HEAD.equals(segmentation.ownerScope())
        || !activeState.sourceBranchId().equals(segmentation.branchId())) {
      throw new ResourceNotFoundException("Segmentation", segmentationId);
    }
  }
}
