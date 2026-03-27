package com.catnib.poc.platform.storage.s3;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.UploadPartRequest;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.UploadPartPresignRequest;

class S3ClientConfigTest {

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
  void localstackPresignerUsesPathStyleWithoutChecksumHeaders() {
    S3ClientConfig config = new S3ClientConfig();
    S3StorageProperties properties =
        new S3StorageProperties("catnib-blobs", "http://localhost:4566", "us-east-1");

    try (var presigner = config.s3Presigner(properties)) {
      var presignedGet =
          presigner.presignGetObject(
              GetObjectPresignRequest.builder()
                  .signatureDuration(Duration.ofMinutes(5))
                  .getObjectRequest(
                      GetObjectRequest.builder()
                          .bucket(properties.bucketName())
                          .key("tenants/test/blob.txt")
                          .build())
                  .build());

      var presignedUploadPart =
          presigner.presignUploadPart(
              UploadPartPresignRequest.builder()
                  .signatureDuration(Duration.ofMinutes(5))
                  .uploadPartRequest(
                      UploadPartRequest.builder()
                          .bucket(properties.bucketName())
                          .key("tenants/test/blob.txt")
                          .uploadId("upload-123")
                          .partNumber(1)
                          .build())
                  .build());

      assertThat(presignedGet.isBrowserExecutable()).isTrue();
      assertThat(presignedGet.url().toString()).contains("/" + properties.bucketName() + "/");
      assertThat(presignedGet.httpRequest().headers().keySet())
          .noneMatch(header -> header.toLowerCase(Locale.ROOT).contains("checksum"));

      assertThat(presignedUploadPart.url().toString())
          .contains("/" + properties.bucketName() + "/");
      assertThat(presignedUploadPart.httpRequest().headers().keySet())
          .noneMatch(header -> header.toLowerCase(Locale.ROOT).contains("checksum"));
    }
  }
}
