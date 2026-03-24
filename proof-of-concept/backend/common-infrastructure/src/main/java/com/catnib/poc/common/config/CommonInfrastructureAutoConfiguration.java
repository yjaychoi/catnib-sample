package com.catnib.poc.common.config;

import com.catnib.poc.common.CommonPackageMarker;
import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.common.cache.CacheRegionFactory;
import com.catnib.poc.common.cache.redis.RedisCacheRegionFactory;
import com.catnib.poc.common.desktop.DesktopRuntimeProperties;
import com.catnib.poc.common.storage.transfer.BlobTransferProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Auto-configuration entry point for common-infrastructure module.
 *
 * <p>Provides ObjectMapper for Jackson 2.x compatibility.
 *
 * <p>Note: Spring Boot 4 auto-configures Jackson 3.x (tools.jackson.databind.json.JsonMapper), but
 * this project uses Jackson 2.x (com.fasterxml.jackson.databind.ObjectMapper). We must provide
 * ObjectMapper manually until we upgrade to Jackson 3.
 *
 * <p>Owns shared common-infrastructure component scanning so runtime application entry points do
 * not need to scan {@code com.catnib.poc.common} directly.
 */
@AutoConfiguration
@AutoConfigureBefore(JacksonAutoConfiguration.class)
@EnableConfigurationProperties({BlobTransferProperties.class, DesktopRuntimeProperties.class})
@ComponentScan(
    basePackageClasses = CommonPackageMarker.class,
    excludeFilters = {
      @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
      @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = AutoConfiguration.class)
    })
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

  @Bean
  @ConditionalOnBean(LettuceConnectionFactory.class)
  @ConditionalOnMissingBean(StringRedisTemplate.class)
  StringRedisTemplate stringRedisTemplate(LettuceConnectionFactory connectionFactory) {
    return new StringRedisTemplate(connectionFactory);
  }

  @Bean
  @Conditional(SaasCondition.class)
  @ConditionalOnBean(LettuceConnectionFactory.class)
  @ConditionalOnProperty(
      name = "catnib.cache.redis.enabled",
      havingValue = "true",
      matchIfMissing = true)
  CacheRegionFactory redisCacheRegionFactory(
      StringRedisTemplate redisTemplate, ObjectMapper objectMapper, MeterRegistry meterRegistry) {
    return new RedisCacheRegionFactory(redisTemplate, objectMapper, meterRegistry);
  }
}
