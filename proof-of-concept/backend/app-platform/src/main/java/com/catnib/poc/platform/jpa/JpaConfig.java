package com.catnib.poc.platform.jpa;

import java.time.Clock;
import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.auditing.DateTimeProvider;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/**
 * JPA configuration for auditing and Hibernate safeguards.
 *
 * <p>Enables automatic population of {@code @CreatedDate}, {@code @LastModifiedDate},
 * {@code @CreatedBy}, and {@code @LastModifiedBy} fields.
 *
 * <p>Also enforces {@code hibernate.hbm2ddl.auto=validate} when {@code
 * spring.jpa.hibernate.ddl-auto=validate} to prevent runtime schema mutations under RLS.
 *
 * <p>Only activates when {@code catnib.jpa.enabled=true} (services with persistence).
 */
@Configuration
@ConditionalOnProperty(name = "catnib.jpa.enabled", havingValue = "true", matchIfMissing = true)
@EnableJpaAuditing(
    auditorAwareRef = "auditorAware",
    dateTimeProviderRef = "auditingDateTimeProvider")
class JpaConfig {
  // AuditorAware bean is provided by SecurityAuditorAware

  @Bean
  @ConditionalOnMissingBean
  Clock systemClock() {
    return Clock.systemUTC();
  }

  @Bean
  @ConditionalOnMissingBean
  DateTimeProvider auditingDateTimeProvider(Clock clock) {
    return () -> Optional.of(java.time.Instant.now(clock));
  }

  @Bean
  @ConditionalOnProperty(name = "spring.jpa.hibernate.ddl-auto", havingValue = "validate")
  HibernatePropertiesCustomizer ddlAutoValidateCustomizer() {
    return (properties) -> properties.put("hibernate.hbm2ddl.auto", "validate");
  }
}
