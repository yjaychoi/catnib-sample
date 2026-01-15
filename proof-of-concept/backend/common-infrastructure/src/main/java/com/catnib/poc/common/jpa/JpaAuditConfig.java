package com.catnib.poc.common.jpa;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/**
 * Configuration for Spring Data JPA Auditing.
 *
 * <p>Enables automatic population of {@code @CreatedDate}, {@code @LastModifiedDate},
 * {@code @CreatedBy}, and {@code @LastModifiedBy} fields.
 *
 * <p>Only activates when {@code catnib.jpa.enabled=true} (services with persistence).
 */
@Configuration
@ConditionalOnProperty(name = "catnib.jpa.enabled", havingValue = "true", matchIfMissing = true)
@EnableJpaAuditing(auditorAwareRef = "auditorAware")
class JpaAuditConfig {
  // AuditorAware bean is provided by SecurityAuditorAware
}
