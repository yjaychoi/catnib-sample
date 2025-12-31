package com.catnib.poc.common.jpa;


import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/**
 * Configuration for Spring Data JPA Auditing.
 *
 * <p>Enables automatic population of {@code @CreatedDate}, {@code @LastModifiedDate}, {@code @CreatedBy}, and
 * {@code @LastModifiedBy} fields.
 */
@Configuration
@EnableJpaAuditing(auditorAwareRef = "auditorAware")
class JpaAuditConfig {
  // AuditorAware bean is provided by implementation (e.g. MockAuditorAware)
}
