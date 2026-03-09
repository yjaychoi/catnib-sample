package com.catnib.poc.desktop.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@BaseDesktopIntegrationTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class DesktopBeanOverrideGuardTest {

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.main.allow-bean-definition-overriding", () -> false);
  }

  @Autowired private Environment environment;

  @Test
  void desktopContextBootsWithRuntimeGuardrailsEnabled() {
    assertThat(
            environment.getProperty("spring.main.allow-bean-definition-overriding", Boolean.class))
        .isFalse();
    assertThat(environment.getProperty("spring.jpa.open-in-view", Boolean.class)).isFalse();
  }
}
