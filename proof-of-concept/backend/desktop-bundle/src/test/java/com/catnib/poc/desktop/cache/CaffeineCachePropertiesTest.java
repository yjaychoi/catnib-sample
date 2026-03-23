package com.catnib.poc.desktop.cache;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class CaffeineCachePropertiesTest {

  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner().withUserConfiguration(Config.class);

  @Test
  void bindsTypedProperties() {
    contextRunner
        .withPropertyValues(
            "catnib.cache.caffeine.maximum-size=321",
            "catnib.cache.caffeine.expire-after-access=true")
        .run(
            context -> {
              CaffeineCacheProperties properties = context.getBean(CaffeineCacheProperties.class);
              assertThat(properties.maximumSize()).isEqualTo(321);
              assertThat(properties.expireAfterAccess()).isTrue();
            });
  }

  @Test
  void usesSensibleDefaultsWhenPropertiesAreAbsent() {
    contextRunner.run(
        context -> {
          CaffeineCacheProperties properties = context.getBean(CaffeineCacheProperties.class);
          assertThat(properties.maximumSize()).isEqualTo(10_000L);
          assertThat(properties.expireAfterAccess()).isFalse();
        });
  }

  @Test
  void rejectsInvalidMaximumSize() {
    contextRunner
        .withPropertyValues("catnib.cache.caffeine.maximum-size=0")
        .run(context -> assertThat(context.getStartupFailure()).isNotNull());
  }

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(CaffeineCacheProperties.class)
  static class Config {}
}
