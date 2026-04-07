package com.catnib.poc.editor.usecase.documentimport;

import com.catnib.poc.contracts.documentio.DeleteSourcePackageRequest;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyRequest;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyResponse;
import com.catnib.poc.contracts.documentio.ImportSourcePackageRequest;
import com.catnib.poc.contracts.documentio.ImportSourcePackageResponse;
import com.catnib.poc.contracts.events.ResourcePermissionsChangedEvent;
import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.domain.document.DocumentRepository.DocumentBootstrapData;
import com.catnib.poc.editor.domain.document.DocumentRepository.DocumentBootstrapResult;
import com.catnib.poc.editor.domain.document.DocumentRepository.DocumentBootstrapSlot;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.dto.documentimport.CreateDocumentImportCommand;
import com.catnib.poc.editor.dto.documentimport.DocumentImportSummary;
import com.catnib.poc.editor.usecase.authz.CheckResourceAccess;
import com.catnib.poc.editor.usecase.authz.EditorRoleBindingStore;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.authz.ResourceRole;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.authz.RoleBindingMutation;
import com.catnib.poc.platform.event.TransactionalEventPublisher;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.security.PrincipalContext;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Orchestrates project-scoped import kickoff and editor-side document bootstrap. */
@Service
@Transactional
public class CreateDocumentImport {

  private static final Logger log = LoggerFactory.getLogger(CreateDocumentImport.class);

  private final ProjectRepository projectRepository;
  private final DocumentRepository documentRepository;
  private final CheckResourceAccess checkResourceAccess;
  private final PrincipalContext principalContext;
  private final EditorRoleBindingStore roleBindingStore;
  private final TranslationStepRepository translationStepRepository;
  private final TransactionalEventPublisher transactionalEventPublisher;
  private final Function<ImportSourcePackageRequest, ImportSourcePackageResponse>
      importSourcePackage;
  private final Function<GetSourcePackageTopologyRequest, GetSourcePackageTopologyResponse>
      getSourcePackageTopology;
  private final Function<DeleteSourcePackageRequest, ?> deleteSourcePackage;

  public CreateDocumentImport(
      ProjectRepository projectRepository,
      DocumentRepository documentRepository,
      CheckResourceAccess checkResourceAccess,
      PrincipalContext principalContext,
      EditorRoleBindingStore roleBindingStore,
      TranslationStepRepository translationStepRepository,
      TransactionalEventPublisher transactionalEventPublisher,
      @Qualifier("importSourcePackage")
          Function<ImportSourcePackageRequest, ImportSourcePackageResponse> importSourcePackage,
      @Qualifier("getSourcePackageTopology")
          Function<GetSourcePackageTopologyRequest, GetSourcePackageTopologyResponse>
              getSourcePackageTopology,
      @Qualifier("deleteSourcePackage")
          Function<DeleteSourcePackageRequest, ?> deleteSourcePackage) {
    this.projectRepository = projectRepository;
    this.documentRepository = documentRepository;
    this.checkResourceAccess = checkResourceAccess;
    this.principalContext = principalContext;
    this.roleBindingStore = roleBindingStore;
    this.translationStepRepository = translationStepRepository;
    this.transactionalEventPublisher = transactionalEventPublisher;
    this.importSourcePackage = importSourcePackage;
    this.getSourcePackageTopology = getSourcePackageTopology;
    this.deleteSourcePackage = deleteSourcePackage;
  }

  public DocumentImportSummary execute(UUID projectId, CreateDocumentImportCommand command) {
    Project project =
        projectRepository
            .findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project", projectId));
    checkResourceAccess.requireProjectAccess(project, ResourceAction.WRITE);

    UUID tenantId = project.getTenantId();
    UUID userId = principalContext.userId();

    ImportSourcePackageResponse importResponse =
        importSourcePackage.apply(
            ImportSourcePackageRequest.newBuilder()
                .setTenantId(tenantId.toString())
                .setUserId(userId.toString())
                .setProjectId(project.getId().toString())
                .setDocumentName(requireNonBlank(command.documentName(), "documentName"))
                .setSourceLang(requireNonBlank(command.sourceLang(), "sourceLang"))
                .setTargetLang(requireNonBlank(command.targetLang(), "targetLang"))
                .setSourceBlobKey(
                    importBlobKey(project, requireNonBlank(command.blobPath(), "blobPath")))
                .build());

    UUID sourcePackageId = requireUuid(importResponse.getSourcePackageId(), "sourcePackageId");
    try {
      GetSourcePackageTopologyResponse topology =
          getSourcePackageTopology.apply(
              GetSourcePackageTopologyRequest.newBuilder()
                  .setTenantId(tenantId.toString())
                  .setUserId(userId.toString())
                  .setSourcePackageId(sourcePackageId.toString())
                  .build());

      Document document =
          documentRepository.saveAndFlush(
              new Document(
                  project.getId(),
                  requireNonBlank(command.documentName(), "documentName"),
                  requireNonBlank(topology.getSourceLang(), "topology.sourceLang"),
                  requireNonBlank(topology.getFormatKind(), "topology.formatKind"),
                  sourcePackageId));

      DocumentBootstrapResult bootstrap =
          documentRepository.bootstrapImportedDocument(
              tenantId, userId, document, bootstrapData(topology));
      var initialStep =
          translationStepRepository.createStep(
              tenantId,
              userId,
              new TranslationStepRepository.CreateStepRequest(
                  document.getId(),
                  document.getSourceLang()
                      + " > "
                      + requireNonBlank(command.targetLang(), "targetLang"),
                  document.getSourceLang(),
                  requireNonBlank(command.targetLang(), "targetLang"),
                  bootstrap.sourceBranchId(),
                  bootstrap.activeSegmentationId(),
                  translationStepRepository.listSourceSegments(bootstrap.activeSegmentationId())));

      roleBindingStore.upsert(
          new RoleBindingMutation(
              tenantId, ResourceType.DOCUMENT, document.getId(), userId, ResourceRole.OWNER));
      transactionalEventPublisher.publishAfterCommit(
          ResourcePermissionsChangedEvent.newBuilder()
              .setTenantId(tenantId.toString())
              .setResourceId(document.getId().toString())
              .addAllAffectedUserIds(List.of(userId.toString()))
              .setResourceTypeEnum(ResourceType.DOCUMENT.toProto())
              .setReason("Role bindings changed")
              .build());

      return new DocumentImportSummary(
          document.getId(),
          sourcePackageId,
          bootstrap.sourceBranchId(),
          bootstrap.activeSegmentationId(),
          initialStep.stepId(),
          topology.getSourceLang(),
          topology.getFormatKind());
    } catch (RuntimeException e) {
      cleanupImportedSourcePackage(tenantId, userId, sourcePackageId);
      throw e;
    }
  }

  private void cleanupImportedSourcePackage(UUID tenantId, UUID userId, UUID sourcePackageId) {
    try {
      var unused =
          deleteSourcePackage.apply(
              DeleteSourcePackageRequest.newBuilder()
                  .setTenantId(tenantId.toString())
                  .setUserId(userId.toString())
                  .setSourcePackageId(sourcePackageId.toString())
                  .build());
    } catch (RuntimeException cleanupFailure) {
      log.warn(
          "Failed to clean up source package {} after editor bootstrap failure",
          sourcePackageId,
          cleanupFailure);
    }
  }

  private String importBlobKey(Project project, String blobPath) {
    return "tenants/"
        + project.getTenantId()
        + "/projects/"
        + project.getId()
        + "/imports/"
        + blobPath;
  }

  private static String requireNonBlank(@Nullable String value, String fieldName) {
    if (value == null || value.isBlank()) {
      throw new PublicBadRequestException(fieldName + " must not be blank");
    }
    return value.trim();
  }

  private static UUID requireUuid(String value, String fieldName) {
    try {
      return UUID.fromString(requireNonBlank(value, fieldName));
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException("Document-io returned invalid " + fieldName, e);
    }
  }

  private static DocumentBootstrapData bootstrapData(GetSourcePackageTopologyResponse topology) {
    List<DocumentBootstrapSlot> slots = new ArrayList<>();
    topology
        .getPackagePartsList()
        .forEach(
            part ->
                part.getReinsertionSlotsList()
                    .forEach(
                        slot ->
                            slots.add(
                                new DocumentBootstrapSlot(
                                    UUID.fromString(slot.getReinsertionSlotId()),
                                    requireNonBlank(
                                        slot.getSourcePlainText(),
                                        "topology.reinsertionSlot.sourcePlainText"),
                                    requireNonBlank(
                                        slot.getStringId(),
                                        "topology.reinsertionSlot.stringId")))));
    return new DocumentBootstrapData(
        requireNonBlank(topology.getSourceLang(), "topology.sourceLang"), slots);
  }
}
