package com.catnib.poc.common.storage.s3;

import com.catnib.poc.common.storage.BlobStore;
import com.catnib.poc.common.storage.exception.BlobAlreadyExistsException;
import com.catnib.poc.common.storage.exception.BlobNotFoundException;
import com.catnib.poc.common.storage.exception.EtagMismatchException;
import com.catnib.poc.common.storage.exception.StorageAccessDeniedException;
import com.catnib.poc.common.storage.exception.StorageException;
import com.catnib.poc.common.storage.exception.TransientStorageException;
import com.catnib.poc.common.storage.model.BlobKey;
import com.catnib.poc.common.storage.model.BlobMetadata;
import com.catnib.poc.common.storage.model.ListResult;
import com.catnib.poc.common.storage.model.MultipartUpload;
import com.catnib.poc.common.storage.model.PartETag;
import com.catnib.poc.common.storage.model.PresignedPart;
import com.catnib.poc.common.storage.model.ReadHandle;
import com.catnib.poc.common.storage.model.WriteSource;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.time.Duration;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.AbortMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompletedMultipartUpload;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.UploadPartRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.UploadPartPresignRequest;

/**
 * S3 implementation of BlobStore.
 *
 * <p>Only activates when {@code catnib.storage.enabled=true} (services with S3 storage).
 */
@Service
@ConditionalOnProperty(name = "catnib.storage.enabled", havingValue = "true")
public class S3BlobStore implements BlobStore {

  private final S3Client s3Client;
  private final S3Presigner s3Presigner;
  private final String bucketName;

  public S3BlobStore(S3Client s3Client, S3Presigner s3Presigner, S3StorageProperties properties) {
    this.s3Client = s3Client;
    this.s3Presigner = s3Presigner;
    this.bucketName = properties.bucketName();
  }

  @Override
  public void put(BlobKey key, WriteSource source, BlobMetadata metadata) {
    try {
      var requestBuilder = PutObjectRequest.builder().bucket(bucketName).key(key.value());

      if (metadata.contentType() != null) {
        requestBuilder.contentType(metadata.contentType());
      }

      try (InputStream is = source.openStream()) {
        s3Client.putObject(
            requestBuilder.build(), RequestBody.fromInputStream(is, source.contentLength()));
      }
    } catch (IOException e) {
      throw new StorageException("Failed to upload blob: " + key.value(), e);
    } catch (S3Exception e) {
      throw mapS3Exception(key, e);
    }
  }

  @Override
  public ReadHandle get(BlobKey key) {
    try {
      var request = GetObjectRequest.builder().bucket(bucketName).key(key.value()).build();
      var response = s3Client.getObject(request);
      var headResponse = response.response();
      var metadata =
          new BlobMetadata(
              headResponse.contentLength(),
              headResponse.contentType(),
              headResponse.lastModified(),
              headResponse.eTag());
      return new S3ReadHandle(response, metadata);
    } catch (NoSuchKeyException e) {
      throw new BlobNotFoundException(key, e);
    } catch (S3Exception e) {
      throw mapS3Exception(key, e);
    }
  }

  @Override
  public BlobMetadata head(BlobKey key) {
    try {
      var request = HeadObjectRequest.builder().bucket(bucketName).key(key.value()).build();
      var response = s3Client.headObject(request);
      return new BlobMetadata(
          response.contentLength(),
          response.contentType(),
          response.lastModified(),
          response.eTag());
    } catch (NoSuchKeyException e) {
      throw new BlobNotFoundException(key, e);
    } catch (S3Exception e) {
      if (e.statusCode() == 404) {
        throw new BlobNotFoundException(key, e);
      }
      throw mapS3Exception(key, e);
    }
  }

  @Override
  public void delete(BlobKey key) {
    try {
      var request = DeleteObjectRequest.builder().bucket(bucketName).key(key.value()).build();
      s3Client.deleteObject(request);
    } catch (S3Exception e) {
      // S3 delete is idempotent - ignore not found
      if (e.statusCode() != 404) {
        throw mapS3Exception(key, e);
      }
    }
  }

  @Override
  public boolean exists(BlobKey key) {
    try {
      var request = HeadObjectRequest.builder().bucket(bucketName).key(key.value()).build();
      s3Client.headObject(request);
      return true;
    } catch (NoSuchKeyException e) {
      return false;
    } catch (S3Exception e) {
      if (e.statusCode() == 404) {
        return false;
      }
      throw mapS3Exception(key, e);
    }
  }

  @Override
  public URL presignGet(BlobKey key, Duration ttl) {
    var getRequest = GetObjectRequest.builder().bucket(bucketName).key(key.value()).build();
    var presignRequest =
        GetObjectPresignRequest.builder()
            .signatureDuration(ttl)
            .getObjectRequest(getRequest)
            .build();
    return s3Presigner.presignGetObject(presignRequest).url();
  }

  @Override
  public URL presignPut(BlobKey key, Duration ttl, String contentType, long contentLength) {
    var putRequest =
        PutObjectRequest.builder()
            .bucket(bucketName)
            .key(key.value())
            .contentType(contentType)
            .contentLength(contentLength)
            .build();
    var presignRequest =
        PutObjectPresignRequest.builder()
            .signatureDuration(ttl)
            .putObjectRequest(putRequest)
            .build();
    return s3Presigner.presignPutObject(presignRequest).url();
  }

  @Override
  public MultipartUpload initiateMultipartUpload(BlobKey key, BlobMetadata metadata) {
    var requestBuilder = CreateMultipartUploadRequest.builder().bucket(bucketName).key(key.value());
    if (metadata.contentType() != null) {
      requestBuilder.contentType(metadata.contentType());
    }
    var response = s3Client.createMultipartUpload(requestBuilder.build());
    return new MultipartUpload(response.uploadId(), key);
  }

  @Override
  public PartETag uploadPart(MultipartUpload upload, int partNumber, WriteSource source) {
    try {
      var request =
          UploadPartRequest.builder()
              .bucket(bucketName)
              .key(upload.key().value())
              .uploadId(upload.uploadId())
              .partNumber(partNumber)
              .contentLength(source.contentLength())
              .build();

      try (InputStream is = source.openStream()) {
        var response =
            s3Client.uploadPart(request, RequestBody.fromInputStream(is, source.contentLength()));
        return new PartETag(partNumber, response.eTag());
      }
    } catch (IOException e) {
      throw new StorageException("Failed to upload part", e);
    } catch (S3Exception e) {
      throw mapS3Exception(upload.key(), e);
    }
  }

  @Override
  public void completeMultipartUpload(MultipartUpload upload, List<PartETag> parts) {
    var completedParts =
        parts.stream()
            .map(p -> CompletedPart.builder().partNumber(p.partNumber()).eTag(p.etag()).build())
            .toList();

    var completedUpload = CompletedMultipartUpload.builder().parts(completedParts).build();
    var request =
        CompleteMultipartUploadRequest.builder()
            .bucket(bucketName)
            .key(upload.key().value())
            .uploadId(upload.uploadId())
            .multipartUpload(completedUpload)
            .build();

    s3Client.completeMultipartUpload(request);
  }

  @Override
  public void abortMultipartUpload(MultipartUpload upload) {
    var request =
        AbortMultipartUploadRequest.builder()
            .bucket(bucketName)
            .key(upload.key().value())
            .uploadId(upload.uploadId())
            .build();
    s3Client.abortMultipartUpload(request);
  }

  @Override
  public PresignedPart presignUploadPart(MultipartUpload upload, int partNumber, Duration ttl) {
    var uploadPartRequest =
        UploadPartRequest.builder()
            .bucket(bucketName)
            .key(upload.key().value())
            .uploadId(upload.uploadId())
            .partNumber(partNumber)
            .build();
    var presignRequest =
        UploadPartPresignRequest.builder()
            .signatureDuration(ttl)
            .uploadPartRequest(uploadPartRequest)
            .build();
    var presigned = s3Presigner.presignUploadPart(presignRequest);
    return new PresignedPart(presigned.url(), partNumber);
  }

  @Override
  public ReadHandle getRange(BlobKey key, long offset, long length) {
    try {
      var range = "bytes=" + offset + "-" + (offset + length - 1);
      var request =
          GetObjectRequest.builder().bucket(bucketName).key(key.value()).range(range).build();
      var response = s3Client.getObject(request);
      var headResponse = response.response();
      var metadata =
          new BlobMetadata(
              headResponse.contentLength(),
              headResponse.contentType(),
              headResponse.lastModified(),
              headResponse.eTag());
      return new S3ReadHandle(response, metadata);
    } catch (NoSuchKeyException e) {
      throw new BlobNotFoundException(key, e);
    } catch (S3Exception e) {
      throw mapS3Exception(key, e);
    }
  }

  @Override
  public void putIfAbsent(BlobKey key, WriteSource source, BlobMetadata metadata) {
    try {
      var requestBuilder =
          PutObjectRequest.builder()
              .bucket(bucketName)
              .key(key.value())
              .ifNoneMatch("*"); // S3 condition: only if key doesn't exist

      if (metadata.contentType() != null) {
        requestBuilder.contentType(metadata.contentType());
      }

      try (InputStream is = source.openStream()) {
        s3Client.putObject(
            requestBuilder.build(), RequestBody.fromInputStream(is, source.contentLength()));
      }
    } catch (S3Exception e) {
      if (e.statusCode() == 412) { // Precondition Failed
        throw new BlobAlreadyExistsException(key);
      }
      throw mapS3Exception(key, e);
    } catch (IOException e) {
      throw new StorageException("Failed to upload blob: " + key.value(), e);
    }
  }

  @Override
  public void putIfMatch(
      BlobKey key, WriteSource source, BlobMetadata metadata, String expectedEtag) {
    try {
      var requestBuilder =
          PutObjectRequest.builder().bucket(bucketName).key(key.value()).ifMatch(expectedEtag);

      if (metadata.contentType() != null) {
        requestBuilder.contentType(metadata.contentType());
      }

      try (InputStream is = source.openStream()) {
        s3Client.putObject(
            requestBuilder.build(), RequestBody.fromInputStream(is, source.contentLength()));
      }
    } catch (S3Exception e) {
      if (e.statusCode() == 412) { // Precondition Failed
        throw new EtagMismatchException(key, expectedEtag);
      }
      if (e.statusCode() == 404) {
        throw new BlobNotFoundException(key, e);
      }
      throw mapS3Exception(key, e);
    } catch (IOException e) {
      throw new StorageException("Failed to upload blob: " + key.value(), e);
    }
  }

  @Override
  public ListResult list(String prefix, int pageSize, @Nullable String continuationToken) {
    validateListArguments(prefix, pageSize, continuationToken);

    var requestBuilder =
        ListObjectsV2Request.builder().bucket(bucketName).prefix(prefix).maxKeys(pageSize);

    if (continuationToken != null) {
      requestBuilder.continuationToken(continuationToken);
    }

    try {
      var response = s3Client.listObjectsV2(requestBuilder.build());
      var keys = response.contents().stream().map(obj -> BlobKey.of(obj.key())).toList();
      return new ListResult(keys, response.nextContinuationToken(), response.isTruncated());
    } catch (S3Exception e) {
      throw mapListException(prefix, e);
    }
  }

  private void validateListArguments(
      String prefix, int pageSize, @Nullable String continuationToken) {
    if (prefix == null) {
      throw new IllegalArgumentException("prefix must not be null");
    }
    if (pageSize <= 0) {
      throw new IllegalArgumentException("pageSize must be greater than 0");
    }
    if (continuationToken != null && continuationToken.isBlank()) {
      throw new IllegalArgumentException("continuationToken must not be blank");
    }
  }

  private StorageException mapS3Exception(BlobKey key, S3Exception e) {
    return switch (e.statusCode()) {
      case 403 -> new StorageAccessDeniedException("Access denied for " + key.value(), e);
      case 500, 502, 503, 504 ->
          new TransientStorageException("Transient S3 error for " + key.value(), e);
      default -> new StorageException("S3 error for " + key.value() + ": " + e.getMessage(), e);
    };
  }

  private StorageException mapListException(String prefix, S3Exception e) {
    return switch (e.statusCode()) {
      case 403 ->
          new StorageAccessDeniedException("Access denied while listing prefix " + prefix, e);
      case 500, 502, 503, 504 ->
          new TransientStorageException("Transient S3 list error for prefix " + prefix, e);
      default ->
          new StorageException("S3 list error for prefix " + prefix + ": " + e.getMessage(), e);
    };
  }

  /** ReadHandle implementation for S3 responses. */
  private static class S3ReadHandle implements ReadHandle {
    private final software.amazon.awssdk.core.ResponseInputStream<?> inputStream;
    private final BlobMetadata metadata;

    S3ReadHandle(
        software.amazon.awssdk.core.ResponseInputStream<?> inputStream, BlobMetadata metadata) {
      this.inputStream = inputStream;
      this.metadata = metadata;
    }

    @Override
    public InputStream asInputStream() {
      return inputStream;
    }

    @Override
    public BlobMetadata metadata() {
      return metadata;
    }

    @Override
    public void close() {
      try {
        inputStream.close();
      } catch (IOException e) {
        // Ignore close errors
      }
    }
  }
}
