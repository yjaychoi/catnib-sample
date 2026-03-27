package com.catnib.poc.desktop.cache;

import com.catnib.poc.platform.DesktopCondition;
import com.github.benmanes.caffeine.cache.Ticker;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;

/** Runtime default ticker seam for desktop Caffeine cache regions. */
@Configuration
@Conditional(DesktopCondition.class)
public class CaffeineTickerConfiguration {

  @Bean
  @ConditionalOnMissingBean
  Ticker systemTicker() {
    return Ticker.systemTicker();
  }
}
