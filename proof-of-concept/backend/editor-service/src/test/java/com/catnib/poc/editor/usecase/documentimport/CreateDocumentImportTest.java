package com.catnib.poc.editor.usecase.documentimport;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.contracts.documentio.DeleteSourcePackageRequest;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyRequest;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyResponse;
import com.catnib.poc.contracts.documentio.ImportSourcePackageRequest;
import com.catnib.poc.contracts.documentio.ImportSourcePackageResponse;
import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.dto.documentimport.CreateDocumentImportCommand;
import com.catnib.poc.editor.usecase.authz.CheckResourceAccess;
import com.catnib.poc.editor.usecase.authz.EditorRoleBindingStore;
import com.catnib.poc.platform.TenantIds;
import com.catnib.poc.platform.UserIds;
import com.catnib.poc.platform.event.TransactionalEventPublisher;
import com.catnib.poc.platform.security.PrincipalContext;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class CreateDocumentImportTest {

  private final ProjectRepository projectRepository = mock(ProjectRepository.class);
  private final DocumentRepository documentRepository = mock(DocumentRepository.class);
  private final CheckResourceAccess checkResourceAccess = mock(CheckResourceAccess.class);
  private final PrincipalContext principalContext = mock(PrincipalContext.class);
  private final EditorRoleBindingStore roleBindingStore = mock(EditorRoleBindingStore.class);
  private final TranslationStepRepository translationStepRepository =
      mock(TranslationStepRepository.class);
  private final TransactionalEventPublisher transactionalEventPublisher =
      mock(TransactionalEventPublisher.class);

  @SuppressWarnings("unchecked")
  private final Function<ImportSourcePackageRequest, ImportSourcePackageResponse>
      importSourcePackage = mock(Function.class);

  @SuppressWarnings("unchecked")
  private final Function<GetSourcePackageTopologyRequest, GetSourcePackageTopologyResponse>
      getSourcePackageTopology = mock(Function.class);

  @SuppressWarnings("unchecked")
  private final Function<DeleteSourcePackageRequest, Object> deleteSourcePackage =
      mock(Function.class);

  private final CreateDocumentImport useCase =
      new CreateDocumentImport(
          projectRepository,
          documentRepository,
          checkResourceAccess,
          principalContext,
          roleBindingStore,
          translationStepRepository,
          transactionalEventPublisher,
          importSourcePackage,
          getSourcePackageTopology,
          deleteSourcePackage);

  @Test
  void bootstrapFailureTriggersCompensatingSourcePackageCleanup() {
    UUID projectId = UUID.randomUUID();
    UUID sourcePackageId = UUID.randomUUID();
    Project project = new Project("Import Project");
    ReflectionTestUtils.setField(project, "id", projectId);
    ReflectionTestUtils.setField(project, "tenantId", TenantIds.DEFAULT_TENANT);
    when(projectRepository.findById(projectId)).thenReturn(Optional.of(project));
    when(principalContext.userId()).thenReturn(UserIds.DEFAULT_USER);
    doNothing()
        .when(checkResourceAccess)
        .requireProjectAccess(project, com.catnib.poc.platform.authz.ResourceAction.WRITE);
    when(importSourcePackage.apply(any()))
        .thenReturn(
            ImportSourcePackageResponse.newBuilder()
                .setSourcePackageId(sourcePackageId.toString())
                .setFormatKind("docx")
                .build());
    when(getSourcePackageTopology.apply(any()))
        .thenReturn(
            GetSourcePackageTopologyResponse.newBuilder()
                .setSourcePackageId(sourcePackageId.toString())
                .setSourceLang("ko-KR")
                .setFormatKind("docx")
                .build());
    when(documentRepository.saveAndFlush(any(Document.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    when(documentRepository.bootstrapImportedDocument(any(), any(), any(), any()))
        .thenThrow(new IllegalStateException("boom"));

    assertThatThrownBy(
            () ->
                useCase.execute(
                    projectId,
                    new CreateDocumentImportCommand(
                        "incoming/proof.docx", "proof.docx", "ko-KR", "en-US")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("boom");

    verify(deleteSourcePackage).apply(any(DeleteSourcePackageRequest.class));
  }
}
