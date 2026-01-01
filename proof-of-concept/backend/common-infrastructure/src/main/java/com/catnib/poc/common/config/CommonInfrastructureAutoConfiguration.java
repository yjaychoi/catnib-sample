package com.catnib.poc.common.config;

import com.catnib.poc.common.event.KafkaEventBus;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Import;

/**
 * Auto-configuration entry point for common-infrastructure module.
 *
 * <p>KafkaEventBus is explicitly imported here (simple @Service with @Conditional guard).
 * InMemoryEventBus is now in desktop-bundle. Storage beans (S3BlobStore, FileSystemBlobStore) are
 * discovered via component scanning to avoid eager initialization issues.
 */
@AutoConfiguration
@Import(KafkaEventBus.class)
public class CommonInfrastructureAutoConfiguration {}
