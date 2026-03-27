package com.catnib.poc.platform.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class RateLimitPropertiesValidationTest {

  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner().withUserConfiguration(Config.class);

  @Test
  void bindsDefaultsWhenConfigurationIsValid() {
    contextRunner.run(
        context -> {
          RateLimitProperties properties = context.getBean(RateLimitProperties.class);
          assertThat(properties.bucketForScope(RateLimitScope.API).getRefillPerSecond())
              .isEqualTo(100);
          assertThat(properties.bucketForScope(RateLimitScope.WS_SEND).getBurst()).isEqualTo(20);
        });
  }

  @Test
  void rejectsNonPositiveRefillPerSecond() {
    contextRunner
        .withPropertyValues("catnib.ratelimit.api.refill-per-second=0")
        .run(context -> assertThat(context.getStartupFailure()).isNotNull());
  }

  @Test
  void rejectsNonPositiveBurst() {
    contextRunner
        .withPropertyValues("catnib.ratelimit.websocket-send.burst=-1")
        .run(context -> assertThat(context.getStartupFailure()).isNotNull());
  }

  @Test
  void unknownScopeIdsFailFast() {
    assertThatThrownBy(() -> RateLimitScope.fromExternalId("not-a-scope"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Unknown rate-limit scope");
  }

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(RateLimitProperties.class)
  static class Config {}
}
