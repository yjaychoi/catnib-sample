package com.catnib.poc.common.config;

import com.catnib.poc.common.CommonPackageMarker;
import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.common.cache.CacheRegionFactory;
import com.catnib.poc.common.cache.redis.RedisCacheRegionFactory;
import com.catnib.poc.common.desktop.DesktopRuntimeProperties;
import com.catnib.poc.common.storage.transfer.BlobTransferProperties;
import io.micrometer.core.instrument.MeterRegistry;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Auto-configuration entry point for common-infrastructure module.
 *
 * <p>Owns shared common-infrastructure component scanning so runtime application entry points do
 * not need to scan {@code com.catnib.poc.common} directly. JSON mapper ownership stays with Spring
 * Boot's native Jackson 3 auto-configuration.
 */
@AutoConfiguration
@EnableConfigurationProperties({BlobTransferProperties.class, DesktopRuntimeProperties.class})
@ComponentScan(
    basePackageClasses = CommonPackageMarker.class,
    excludeFilters = {
      @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
      @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = AutoConfiguration.class)
    })
@Import(RlsDataSourceHealthAutoConfiguration.class)
public class CommonInfrastructureAutoConfiguration {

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
      StringRedisTemplate redisTemplate,
      @Nullable ObjectMapper objectMapper,
      MeterRegistry meterRegistry) {
    if (objectMapper == null) {
      throw new IllegalStateException("Spring Boot did not provide a Jackson ObjectMapper bean");
    }
    return new RedisCacheRegionFactory(redisTemplate, objectMapper, meterRegistry);
  }
}
