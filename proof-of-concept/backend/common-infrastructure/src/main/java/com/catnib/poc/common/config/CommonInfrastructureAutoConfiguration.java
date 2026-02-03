package com.catnib.poc.common.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/**
 * Auto-configuration entry point for common-infrastructure module.
 *
 * <p>Provides ObjectMapper for Jackson 2.x compatibility.
 *
 * <p>Note: Spring Boot 4 auto-configures Jackson 3.x (tools.jackson.databind.json.JsonMapper), but
 * this project uses Jackson 2.x (com.fasterxml.jackson.databind.ObjectMapper). We must provide
 * ObjectMapper manually until we upgrade to Jackson 3.
 *
 * <p>Infrastructure beans (KafkaEventBus, RedisCacheStore) and utility beans
 * (SecurityTenantResolver, SecurityAuditorAware) are discovered via component scanning.
 */
@AutoConfiguration
@AutoConfigureBefore(JacksonAutoConfiguration.class)
@Import(RlsDataSourceHealthAutoConfiguration.class)
public class CommonInfrastructureAutoConfiguration {

  /**
   * Provides ObjectMapper for Jackson 2.x.
   *
   * <p>Spring Boot 4's JacksonAutoConfiguration only creates beans for Jackson 3.x
   * (tools.jackson.databind.json.JsonMapper). Since we're using Jackson 2.x, we must provide
   * ObjectMapper ourselves.
   *
   * <p>Configured with JSR-310 datetime support and standard serialization settings.
   */
  @Bean
  @ConditionalOnMissingBean
  ObjectMapper objectMapper() {
    ObjectMapper mapper = new ObjectMapper();
    mapper.registerModule(new JavaTimeModule());
    mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    return mapper;
  }
}
