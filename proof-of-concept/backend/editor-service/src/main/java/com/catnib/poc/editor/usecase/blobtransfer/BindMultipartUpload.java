package com.catnib.poc.editor.usecase.blobtransfer;

import com.catnib.poc.editor.dto.blobtransfer.BindMultipartUploadCommand;
import com.catnib.poc.platform.SaasCondition;
import com.catnib.poc.platform.authz.ResourceAction;
import java.util.UUID;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Conditional(SaasCondition.class)
@Transactional
public class BindMultipartUpload {

  private final BlobTransferSupport support;
  private final MultipartBlobTransferSessionStore sessionStore;

  BindMultipartUpload(BlobTransferSupport support, MultipartBlobTransferSessionStore sessionStore) {
    this.support = support;
    this.sessionStore = sessionStore;
  }

  public void execute(UUID projectId, BindMultipartUploadCommand command) {
    support.requireProject(projectId, ResourceAction.WRITE);
    support.requireMultipartUploadSupported();
    sessionStore.bindUploadId(
        projectId, support.currentUserId(), command.sessionToken(), command.uploadId());
  }
}
