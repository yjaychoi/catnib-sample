package com.catnib.poc.desktop.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.desktop.event.InMemoryEventBus;
import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import com.catnib.poc.platform.event.EventBus;
import com.catnib.poc.platform.event.KafkaEventBus;
import com.catnib.poc.platform.ratelimit.DistributedRateLimiter;
import com.catnib.poc.platform.ratelimit.InMemoryDistributedRateLimiter;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Tests that desktop-bundle uses InMemoryEventBus (not Kafka) when desktop profile is active.
 *
 * <p>The desktop-bundle module automatically configures the desktop profile and includes
 * InMemoryEventBus, so no mock beans are needed. This test verifies the production configuration.
 */
@BaseDesktopIntegrationTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class DesktopProfileConditionsTest {

  @TempDir
  @SuppressWarnings("NullAway.Init") // Initialized by JUnit before tests
  static Path tempDir;

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    registry.add("catnib.desktop.data-dir", () -> tempDir.toString());
  }

  @Autowired private EventBus eventBus;
  @Autowired private DistributedRateLimiter distributedRateLimiter;

  @Test
  void eventBusShouldBeInMemory() {
    // Desktop bundle should use InMemoryEventBus (Caffeine cache, local event bus)
    assertThat(eventBus)
        .as("Desktop mode should use InMemoryEventBus, not KafkaEventBus")
        .isInstanceOf(InMemoryEventBus.class)
        .isNotInstanceOf(KafkaEventBus.class);
  }

  @Test
  void distributedRateLimiterShouldBeInMemory() {
    assertThat(distributedRateLimiter).isInstanceOf(InMemoryDistributedRateLimiter.class);
  }
}
