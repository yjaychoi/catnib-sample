package com.catnib.poc.common.storage.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.storage.model.BlobKey;
import com.catnib.poc.common.storage.model.PartETag;
import com.catnib.poc.common.storage.s3.S3ClientConfig;
import com.catnib.poc.common.storage.s3.S3StorageProperties;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class S3BlobTransferExecutionStrategyTest {

  private static final String ACCESS_KEY_PROPERTY = "aws.accessKeyId";
  private static final String SECRET_KEY_PROPERTY = "aws.secretAccessKey";

  @BeforeEach
  void setUpCredentials() {
    System.setProperty(ACCESS_KEY_PROPERTY, "test-access-key");
    System.setProperty(SECRET_KEY_PROPERTY, "test-secret-key");
  }

  @AfterEach
  void clearCredentials() {
    System.clearProperty(ACCESS_KEY_PROPERTY);
    System.clearProperty(SECRET_KEY_PROPERTY);
  }

  @Test
  void descriptorIssuanceCapturesHeadersPayloadsAndCapabilities() {
    S3ClientConfig config = new S3ClientConfig();
    S3StorageProperties storageProperties =
        new S3StorageProperties("catnib-blobs", "http://localhost:4566", "us-east-1");
    BlobTransferProperties transferProperties = new BlobTransferProperties(null, null);

    try (var presigner = config.s3Presigner(storageProperties)) {
      S3BlobTransferExecutionStrategy strategy =
          new S3BlobTransferExecutionStrategy(presigner, storageProperties, transferProperties);
      BlobKey key = BlobKey.of("tenants/test/projects/demo/blobs/report.txt");

      BlobTransferDescriptor download = strategy.issueDownload(key, null);
      BlobTransferDescriptor upload = strategy.issueUpload(key, "text/plain", 128, null);
      BlobTransferDescriptor create = strategy.issueMultipartCreate(key, "text/plain", null);
      BlobTransferDescriptor part = strategy.issueMultipartPart(key, "upload-123", 1, null);
      BlobTransferDescriptor complete =
          strategy.issueMultipartComplete(
              key, "upload-123", List.of(new PartETag(1, "\"etag-1\"")), null);
      BlobTransferDescriptor abort = strategy.issueMultipartAbort(key, "upload-123", null);

      assertThat(strategy.capabilities().multipartUploadSupported()).isTrue();

      assertThat(download.kind()).isEqualTo(BlobTransferKind.DOWNLOAD);
      assertThat(download.method()).isEqualTo(BlobTransferHttpMethod.GET);
      assertThat(download.authRequirement()).isEqualTo(BlobTransferAuthRequirement.NONE);
      assertThat(download.expirationEnforced()).isTrue();
      assertThat(download.url()).contains("/catnib-blobs/");
      assertThat(download.browserExecutable()).isTrue();

      assertThat(upload.kind()).isEqualTo(BlobTransferKind.UPLOAD);
      assertThat(upload.method()).isEqualTo(BlobTransferHttpMethod.PUT);
      assertThat(upload.headers()).containsEntry("Content-Type", "text/plain");
      assertThat(upload.responseHeadersToCapture()).containsExactly("ETag");

      assertThat(create.kind()).isEqualTo(BlobTransferKind.MULTIPART_CREATE);
      assertThat(create.method()).isEqualTo(BlobTransferHttpMethod.POST);

      assertThat(part.kind()).isEqualTo(BlobTransferKind.MULTIPART_UPLOAD_PART);
      assertThat(part.method()).isEqualTo(BlobTransferHttpMethod.PUT);
      assertThat(part.responseHeadersToCapture()).containsExactly("ETag");

      assertThat(complete.kind()).isEqualTo(BlobTransferKind.MULTIPART_COMPLETE);
      assertThat(complete.payloadBase64()).isNotBlank();
      assertThat(complete.browserExecutable()).isFalse();

      assertThat(abort.kind()).isEqualTo(BlobTransferKind.MULTIPART_ABORT);
      assertThat(abort.method()).isEqualTo(BlobTransferHttpMethod.DELETE);
    }
  }
}
