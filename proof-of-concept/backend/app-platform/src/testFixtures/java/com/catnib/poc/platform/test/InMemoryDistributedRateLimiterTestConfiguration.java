package com.catnib.poc.platform.test;

import com.catnib.poc.platform.ratelimit.DistributedRateLimiter;
import com.catnib.poc.platform.ratelimit.InMemoryDistributedRateLimiter;
import com.catnib.poc.platform.ratelimit.RateLimitProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Explicit no-Redis rate-limiter fallback for SaaS test contexts.
 *
 * <p>This keeps test boot behavior intentional after the desktop-owned in-memory limiter is removed
 * from production component scanning in {@code app-platform}.
 */
@TestConfiguration
@EnableConfigurationProperties(RateLimitProperties.class)
public class InMemoryDistributedRateLimiterTestConfiguration {

  @Bean
  @ConditionalOnMissingBean(DistributedRateLimiter.class)
  DistributedRateLimiter inMemoryDistributedRateLimiter(RateLimitProperties properties) {
    return new InMemoryDistributedRateLimiter(properties);
  }
}
