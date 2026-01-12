package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.common.test.WithDefaultSecurityContext;
import com.catnib.poc.contracts.events.TranslationUnitCreatedEvent;
import com.catnib.poc.desktop.DesktopBundleApplication;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Integration test for event fan-out in desktop bundle mode.
 *
 * <p>Verifies that the InMemoryEventBus correctly delivers events from publishers
 * (CreateTranslationUnits) to subscribers (EventBusSubscriber).
 *
 * <p>In desktop mode, all components run in-process, so events should be delivered asynchronously
 * to subscribed handlers via the executor pool.
 */
@SpringBootTest(classes = DesktopBundleApplication.class)
@ActiveProfiles(ProfileNames.DESKTOP)
@WithDefaultSecurityContext
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class EventFanOutIntegrationTest {

  @TempDir
  @SuppressWarnings("NullAway.Init")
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
  void eventBusDeliversEventsToSubscribers() throws InterruptedException {
    CountDownLatch latch = new CountDownLatch(1);
    AtomicReference<TranslationUnitCreatedEvent> receivedEvent = new AtomicReference<>();

    eventBus.subscribe(
        TranslationUnitCreatedEvent.class,
        event -> {
          receivedEvent.set(event);
          latch.countDown();
        });

    // Act: Publish an event
    TranslationUnitCreatedEvent event =
        TranslationUnitCreatedEvent.newBuilder()
            .setTmId("tm-123")
            .setTuId("tu-456")
            .setSourceLang("en")
            .setSourceSeg("Hello world")
            .build();
    eventBus.publish(event);

    // Assert: Event was delivered
    boolean delivered = latch.await(5, TimeUnit.SECONDS);
    assertThat(delivered).isTrue();
    assertThat(receivedEvent.get()).isNotNull();
    assertThat(receivedEvent.get().getTmId()).isEqualTo("tm-123");
    assertThat(receivedEvent.get().getTuId()).isEqualTo("tu-456");
  }

  @Test
  void multipleSubscribersReceiveEvents() throws InterruptedException {
    CountDownLatch latch = new CountDownLatch(3);

    // Subscribe multiple handlers
    for (int i = 0; i < 3; i++) {
      eventBus.subscribe(TranslationUnitCreatedEvent.class, event -> latch.countDown());
    }

    // Publish event
    TranslationUnitCreatedEvent event =
        TranslationUnitCreatedEvent.newBuilder()
            .setTmId("tm-broadcast")
            .setTuId("tu-broadcast")
            .setSourceLang("en")
            .setSourceSeg("Broadcast test")
            .build();
    eventBus.publish(event);

    // All subscribers should receive the event
    boolean allReceived = latch.await(5, TimeUnit.SECONDS);
    assertThat(allReceived).isTrue();
  }
}
