package com.catnib.poc.platform.storage.transfer;

import com.catnib.poc.platform.storage.model.BlobKey;
import com.catnib.poc.platform.storage.model.PartETag;
import com.catnib.poc.platform.storage.s3.S3StorageProperties;
import java.net.URI;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.model.AbortMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompletedMultipartUpload;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.UploadPartRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.AbortMultipartUploadPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.CompleteMultipartUploadPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.CreateMultipartUploadPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.UploadPartPresignRequest;

/**
 * Mints executable direct-to-S3 transport descriptors for SaaS runtimes.
 *
 * <p>This component issues client-executable transfer requests. It does not define the backend
 * storage API contract.
 */
@Service
@ConditionalOnProperty(name = "catnib.storage.enabled", havingValue = "true")
public class S3BlobTransferIssuer implements BlobTransferIssuer {

  private static final BlobTransferCapabilities CAPABILITIES = new BlobTransferCapabilities(true);

  private final S3Presigner s3Presigner;
  private final String bucketName;
  private final BlobTransferProperties properties;

  public S3BlobTransferIssuer(
      S3Presigner s3Presigner,
      S3StorageProperties storageProperties,
      BlobTransferProperties properties) {
    this.s3Presigner = s3Presigner;
    this.bucketName = storageProperties.bucketName();
    this.properties = properties;
  }

  @Override
  public BlobTransferCapabilities capabilities() {
    return CAPABILITIES;
  }

  @Override
  public BlobTransferDescriptor issueDownload(BlobKey key, @Nullable URI publicBaseUri) {
    var presignedRequest =
        s3Presigner.presignGetObject(
            GetObjectPresignRequest.builder()
                .signatureDuration(properties.resolvedDescriptorTtl())
                .getObjectRequest(
                    GetObjectRequest.builder().bucket(bucketName).key(key.value()).build())
                .build());
    return BlobTransferDescriptors.fromPresignedRequest(
        BlobTransferKind.DOWNLOAD, presignedRequest, List.of());
  }

  @Override
  public BlobTransferDescriptor issueUpload(
      BlobKey key, String contentType, long contentLength, @Nullable URI publicBaseUri) {
    var putObjectRequest =
        PutObjectRequest.builder()
            .bucket(bucketName)
            .key(key.value())
            .contentType(contentType)
            .build();
    var presignedRequest =
        s3Presigner.presignPutObject(
            PutObjectPresignRequest.builder()
                .signatureDuration(properties.resolvedDescriptorTtl())
                .putObjectRequest(putObjectRequest)
                .build());
    return BlobTransferDescriptors.fromPresignedRequest(
        BlobTransferKind.UPLOAD, presignedRequest, List.of("ETag"));
  }

  @Override
  public BlobTransferDescriptor issueMultipartCreate(
      BlobKey key, String contentType, @Nullable URI publicBaseUri) {
    var createRequestBuilder =
        CreateMultipartUploadRequest.builder().bucket(bucketName).key(key.value());
    if (!contentType.isBlank()) {
      createRequestBuilder.contentType(contentType);
    }
    var presignedRequest =
        s3Presigner.presignCreateMultipartUpload(
            CreateMultipartUploadPresignRequest.builder()
                .signatureDuration(properties.resolvedDescriptorTtl())
                .createMultipartUploadRequest(createRequestBuilder.build())
                .build());
    return BlobTransferDescriptors.fromPresignedRequest(
        BlobTransferKind.MULTIPART_CREATE, presignedRequest, List.of());
  }

  @Override
  public BlobTransferDescriptor issueMultipartPart(
      BlobKey key, String uploadId, int partNumber, @Nullable URI publicBaseUri) {
    var presignedRequest =
        s3Presigner.presignUploadPart(
            UploadPartPresignRequest.builder()
                .signatureDuration(properties.resolvedDescriptorTtl())
                .uploadPartRequest(
                    UploadPartRequest.builder()
                        .bucket(bucketName)
                        .key(key.value())
                        .uploadId(uploadId)
                        .partNumber(partNumber)
                        .build())
                .build());
    return BlobTransferDescriptors.fromPresignedRequest(
        BlobTransferKind.MULTIPART_UPLOAD_PART, presignedRequest, List.of("ETag"));
  }

  @Override
  public BlobTransferDescriptor issueMultipartComplete(
      BlobKey key, String uploadId, List<PartETag> parts, @Nullable URI publicBaseUri) {
    var completedParts =
        parts.stream()
            .map(
                part ->
                    CompletedPart.builder().partNumber(part.partNumber()).eTag(part.etag()).build())
            .toList();
    var completeRequest =
        CompleteMultipartUploadRequest.builder()
            .bucket(bucketName)
            .key(key.value())
            .uploadId(uploadId)
            .multipartUpload(CompletedMultipartUpload.builder().parts(completedParts).build())
            .build();
    var presignedRequest =
        s3Presigner.presignCompleteMultipartUpload(
            CompleteMultipartUploadPresignRequest.builder()
                .signatureDuration(properties.resolvedDescriptorTtl())
                .completeMultipartUploadRequest(completeRequest)
                .build());
    return BlobTransferDescriptors.fromPresignedRequest(
        BlobTransferKind.MULTIPART_COMPLETE, presignedRequest, List.of());
  }

  @Override
  public BlobTransferDescriptor issueMultipartAbort(
      BlobKey key, String uploadId, @Nullable URI publicBaseUri) {
    var presignedRequest =
        s3Presigner.presignAbortMultipartUpload(
            AbortMultipartUploadPresignRequest.builder()
                .signatureDuration(properties.resolvedDescriptorTtl())
                .abortMultipartUploadRequest(
                    AbortMultipartUploadRequest.builder()
                        .bucket(bucketName)
                        .key(key.value())
                        .uploadId(uploadId)
                        .build())
                .build());
    return BlobTransferDescriptors.fromPresignedRequest(
        BlobTransferKind.MULTIPART_ABORT, presignedRequest, List.of());
  }
}
