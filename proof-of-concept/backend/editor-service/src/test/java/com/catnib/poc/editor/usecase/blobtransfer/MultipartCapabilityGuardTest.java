package com.catnib.poc.editor.usecase.blobtransfer;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.dto.blobtransfer.BindMultipartUploadCommand;
import com.catnib.poc.editor.dto.blobtransfer.IssueMultipartCreateCommand;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import java.net.URI;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MultipartCapabilityGuardTest {

  private static final String UNSUPPORTED_MESSAGE =
      "Multipart uploads are not supported for this runtime";

  private final BlobTransferSupport support = mock(BlobTransferSupport.class);
  private final MultipartBlobTransferSessionStore sessionStore =
      mock(MultipartBlobTransferSessionStore.class);

  @Test
  void issueMultipartCreateFailsBeforeMutatingSessionStateWhenMultipartIsUnsupported() {
    UUID projectId = UUID.randomUUID();
    Project project = mock(Project.class);
    when(support.requireProject(projectId, ResourceAction.WRITE)).thenReturn(project);
    doThrow(new PublicBadRequestException(UNSUPPORTED_MESSAGE))
        .when(support)
        .requireMultipartUploadSupported();

    IssueMultipartCreate useCase = new IssueMultipartCreate(support, sessionStore);

    assertThatThrownBy(
            () ->
                useCase.execute(
                    projectId,
                    new IssueMultipartCreateCommand("artifacts/report.txt", "text/plain"),
                    URI.create("http://localhost:8083")))
        .isInstanceOf(PublicBadRequestException.class)
        .hasMessage(UNSUPPORTED_MESSAGE);

    verify(support).requireProject(projectId, ResourceAction.WRITE);
    verify(support).requireMultipartUploadSupported();
    verifyNoMoreInteractions(support);
    verifyNoInteractions(sessionStore);
  }

  @Test
  void bindMultipartUploadFailsBeforeMutatingSessionStateWhenMultipartIsUnsupported() {
    UUID projectId = UUID.randomUUID();
    when(support.requireProject(projectId, ResourceAction.WRITE)).thenReturn(mock(Project.class));
    doThrow(new PublicBadRequestException(UNSUPPORTED_MESSAGE))
        .when(support)
        .requireMultipartUploadSupported();

    BindMultipartUpload useCase = new BindMultipartUpload(support, sessionStore);

    assertThatThrownBy(
            () ->
                useCase.execute(
                    projectId, new BindMultipartUploadCommand("session-token", "upload-id")))
        .isInstanceOf(PublicBadRequestException.class)
        .hasMessage(UNSUPPORTED_MESSAGE);

    verify(support).requireProject(projectId, ResourceAction.WRITE);
    verify(support).requireMultipartUploadSupported();
    verifyNoMoreInteractions(support);
    verifyNoInteractions(sessionStore);
  }
}
