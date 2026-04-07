package com.catnib.poc.platform.storage.s3;

import com.catnib.poc.platform.storage.BlobStore;
import com.catnib.poc.platform.storage.BlobStoreContractTest;
import com.catnib.poc.platform.storage.exception.StorageAccessDeniedException;
import com.catnib.poc.platform.storage.exception.StorageException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.localstack.LocalStackContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * Integration tests for S3BlobStore using LocalStack.
 *
 * <p>Extends BlobStoreContractTest to verify all contract requirements.
 */
@Testcontainers
@SuppressWarnings("resource")
class S3BlobStoreIntegrationTest extends BlobStoreContractTest {

  private static final String BUCKET_NAME = "test-bucket";

  @Container
  private static final LocalStackContainer localstack =
      new LocalStackContainer(DockerImageName.parse("localstack/localstack:4.6"))
          .withServices(LocalStackContainer.Service.S3);

  private static S3Client s3Client;
  private static S3Presigner s3Presigner;

  @BeforeAll
  static void setUp() {
    var credentials =
        AwsBasicCredentials.create(localstack.getAccessKey(), localstack.getSecretKey());
    var credentialsProvider = StaticCredentialsProvider.create(credentials);

    s3Client =
        S3Client.builder()
            .endpointOverride(localstack.getEndpoint())
            .credentialsProvider(credentialsProvider)
            .region(Region.of(localstack.getRegion()))
            .forcePathStyle(true)
            .build();

    s3Presigner =
        S3Presigner.builder()
            .endpointOverride(localstack.getEndpoint())
            .credentialsProvider(credentialsProvider)
            .region(Region.of(localstack.getRegion()))
            .build();

    // Create bucket
    s3Client.createBucket(CreateBucketRequest.builder().bucket(BUCKET_NAME).build());
  }

  @AfterAll
  static void tearDown() {
    if (s3Presigner != null) {
      s3Presigner.close();
    }
    if (s3Client != null) {
      s3Client.close();
    }
  }

  @Override
  protected BlobStore createBlobStore() {
    var properties =
        new S3StorageProperties(
            BUCKET_NAME,
            localstack.getEndpoint().toString(),
            localstack.getRegion(),
            localstack.getAccessKey(),
            localstack.getSecretKey());
    return new S3BlobStore(s3Client, properties);
  }

  @Test
  void listRejectsNonPositivePageSize() {
    BlobStore store = createBlobStore();

    org.assertj.core.api.Assertions.assertThatThrownBy(() -> store.list("", 0, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("pageSize must be greater than 0");
  }

  @Test
  void listRejectsBlankContinuationToken() {
    BlobStore store = createBlobStore();

    org.assertj.core.api.Assertions.assertThatThrownBy(() -> store.list("", 10, " "))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("continuationToken must not be blank");
  }

  @Test
  void listMapsMissingBucketToSharedStorageExceptionContract() {
    BlobStore store =
        new S3BlobStore(
            s3Client,
            new S3StorageProperties(
                "missing-bucket",
                localstack.getEndpoint().toString(),
                localstack.getRegion(),
                localstack.getAccessKey(),
                localstack.getSecretKey()));

    org.assertj.core.api.Assertions.assertThatThrownBy(() -> store.list("", 10, null))
        .isInstanceOf(StorageException.class)
        .isNotInstanceOf(StorageAccessDeniedException.class);
  }
}
