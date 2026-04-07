package com.catnib.poc.platform.storage.s3;

import java.net.URI;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * Configuration for S3 client beans.
 *
 * <p>Only activates when {@code catnib.storage.enabled=true} (services with S3 storage).
 */
@Configuration
@ConditionalOnProperty(name = "catnib.storage.enabled", havingValue = "true")
@EnableConfigurationProperties(S3StorageProperties.class)
public class S3ClientConfig {

  @Bean
  public S3Client s3Client(S3StorageProperties properties) {
    var builder =
        S3Client.builder()
            .region(Region.of(properties.region()))
            .credentialsProvider(credentialsProvider(properties));

    // LocalStack support: use path-style access and custom endpoint
    if (hasEndpointOverride(properties)) {
      builder
          .endpointOverride(URI.create(properties.endpoint()))
          .forcePathStyle(true)
          .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
          .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED);
    }

    return builder.build();
  }

  @Bean
  public S3Presigner s3Presigner(S3StorageProperties properties) {
    var builder =
        S3Presigner.builder()
            .region(Region.of(properties.region()))
            .credentialsProvider(credentialsProvider(properties));

    // LocalStack support: use path-style access and custom endpoint
    if (hasEndpointOverride(properties)) {
      builder
          .endpointOverride(URI.create(properties.endpoint()))
          .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build());
    }

    return builder.build();
  }

  private AwsCredentialsProvider credentialsProvider(S3StorageProperties properties) {
    boolean accessKeyConfigured =
        properties.accessKey() != null && !properties.accessKey().isBlank();
    boolean secretKeyConfigured =
        properties.secretKey() != null && !properties.secretKey().isBlank();

    if (accessKeyConfigured != secretKeyConfigured) {
      throw new IllegalStateException(
          "catnib.storage.s3.access-key and secret-key must either both be configured or both be omitted");
    }

    if (accessKeyConfigured) {
      return StaticCredentialsProvider.create(
          AwsBasicCredentials.create(properties.accessKey(), properties.secretKey()));
    }
    return DefaultCredentialsProvider.builder().build();
  }

  private boolean hasEndpointOverride(S3StorageProperties properties) {
    return properties.endpoint() != null && !properties.endpoint().isBlank();
  }
}
