package com.catnib.poc.platform.storage.s3;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for S3 storage.
 *
 * @param bucketName The S3 bucket name
 * @param endpoint Optional endpoint override for LocalStack
 * @param region AWS region
 */
@ConfigurationProperties(prefix = "catnib.storage.s3")
public record S3StorageProperties(String bucketName, @Nullable String endpoint, String region) {}
