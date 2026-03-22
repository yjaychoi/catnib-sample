package com.catnib.poc.desktop.storage.transfer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.common.storage.model.BlobKey;
import com.catnib.poc.common.storage.transfer.BlobTransferAuthRequirement;
import com.catnib.poc.common.storage.transfer.BlobTransferDescriptor;
import com.catnib.poc.common.storage.transfer.BlobTransferKind;
import com.catnib.poc.common.storage.transfer.BlobTransferProperties;
import java.net.URI;
import org.junit.jupiter.api.Test;

class DesktopBlobTransferExecutionStrategyTest {

  @Test
  void desktopDescriptorsUseRequestAwareBaseUriAndEncodedBlobPaths() {
    DesktopBlobTransferExecutionStrategy strategy =
        new DesktopBlobTransferExecutionStrategy(new BlobTransferProperties(null, null));
    BlobKey key = BlobKey.of("folder with spaces/report #1?.txt");

    BlobTransferDescriptor upload =
        strategy.issueUpload(
            key, "application/vnd.catnib.blob", 42, URI.create("http://localhost:18085/app"));
    BlobTransferDescriptor download =
        strategy.issueDownload(key, URI.create("http://localhost:18085/app"));

    assertThat(upload.kind()).isEqualTo(BlobTransferKind.UPLOAD);
    assertThat(upload.url())
        .isEqualTo("http://localhost:18085/app/blobs/folder%20with%20spaces/report%20%231%3F.txt");
    assertThat(upload.headers())
        .containsEntry("Content-Type", "application/vnd.catnib.blob")
        .containsEntry("Content-Length", "42");
    assertThat(upload.authRequirement()).isEqualTo(BlobTransferAuthRequirement.DESKTOP_SESSION);
    assertThat(upload.expirationEnforced()).isFalse();
    assertThat(upload.browserExecutable()).isFalse();

    assertThat(download.kind()).isEqualTo(BlobTransferKind.DOWNLOAD);
    assertThat(download.url())
        .isEqualTo("http://localhost:18085/app/blobs/folder%20with%20spaces/report%20%231%3F.txt");
  }

  @Test
  void desktopMultipartDescriptorsAreExplicitlyUnsupported() {
    DesktopBlobTransferExecutionStrategy strategy =
        new DesktopBlobTransferExecutionStrategy(new BlobTransferProperties(null, null));

    assertThatThrownBy(
            () ->
                strategy.issueMultipartCreate(
                    BlobKey.of("artifacts/report.txt"),
                    "text/plain",
                    URI.create("http://localhost:8085")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Multipart uploads are not supported on desktop");
  }
}
