package com.catnib.poc.common.jpa;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/**
 * Configuration for Spring Data JPA Auditing.
 *
 * <p>Enables automatic population of {@code @CreatedDate}, {@code @LastModifiedDate},
 * {@code @CreatedBy}, and {@code @LastModifiedBy} fields.
 *
 * <p>Only activates when an EntityManagerFactory bean is present (i.e., JPA is fully configured).
 */
@Configuration
@ConditionalOnBean(EntityManagerFactory.class)
@EnableJpaAuditing(auditorAwareRef = "auditorAware")
class JpaAuditConfig {
  // AuditorAware bean is provided by implementation (e.g. MockAuditorAware)
}
