package com.catnib.poc.common.storage.s3;

import com.catnib.poc.common.SaasCondition;
import java.net.URI;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** Configuration for S3 client beans in SaaS mode. */
@Configuration
@Conditional(SaasCondition.class)
@EnableConfigurationProperties(S3StorageProperties.class)
public class S3ClientConfig {

  @Bean
  public S3Client s3Client(S3StorageProperties properties) {
    var builder =
        S3Client.builder()
            .region(Region.of(properties.region()))
            .credentialsProvider(DefaultCredentialsProvider.create());

    // LocalStack support: use path-style access and custom endpoint
    if (properties.endpoint() != null) {
      builder.endpointOverride(URI.create(properties.endpoint())).forcePathStyle(true);
    }

    return builder.build();
  }

  @Bean
  public S3Presigner s3Presigner(S3StorageProperties properties) {
    var builder =
        S3Presigner.builder()
            .region(Region.of(properties.region()))
            .credentialsProvider(DefaultCredentialsProvider.create());

    // LocalStack support: use path-style access and custom endpoint
    if (properties.endpoint() != null) {
      builder
          .endpointOverride(URI.create(properties.endpoint()))
          .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build());
    }

    return builder.build();
  }
}
