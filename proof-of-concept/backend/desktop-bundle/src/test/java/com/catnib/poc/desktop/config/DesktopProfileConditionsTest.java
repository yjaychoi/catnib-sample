package com.catnib.poc.desktop.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.common.event.KafkaEventBus;
import com.catnib.poc.desktop.DesktopBundleApplication;
import com.catnib.poc.desktop.event.InMemoryEventBus;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Tests that desktop-bundle uses InMemoryEventBus (not Kafka) when desktop profile is active.
 *
 * <p>The desktop-bundle module automatically configures the desktop profile and includes
 * InMemoryEventBus, so no mock beans are needed. This test verifies the production configuration.
 */
@SpringBootTest(classes = DesktopBundleApplication.class)
@ActiveProfiles(ProfileNames.DESKTOP)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class DesktopProfileConditionsTest {

  @TempDir
  @SuppressWarnings("NullAway.Init") // Initialized by JUnit before tests
  static Path tempDir;

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "catnib.datasource.contexts.editor-service.url",
        () -> "jdbc:sqlite:" + tempDir.resolve("editor.db"));
    registry.add(
        "catnib.datasource.contexts.tm-service.url",
        () -> "jdbc:sqlite:" + tempDir.resolve("tm.db"));
    registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
  }

  @Autowired private EventBus eventBus;

  @Test
  void eventBusShouldBeInMemory() {
    // Desktop bundle should use InMemoryEventBus (Caffeine cache, local event bus)
    assertThat(eventBus)
        .as("Desktop mode should use InMemoryEventBus, not KafkaEventBus")
        .isInstanceOf(InMemoryEventBus.class)
        .isNotInstanceOf(KafkaEventBus.class);
  }
}
