package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import com.catnib.poc.realtime.dto.TranslationUnitCreatedMessage;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand;
import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand.TranslationUnitInput;
import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand.VariantInput;
import com.catnib.poc.tm.usecase.tu.CreateTranslationUnits;
import java.lang.reflect.Type;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.Environment;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/**
 * End-to-end integration test for the real-time event flow.
 *
 * <p>Tests the complete flow:
 *
 * <ol>
 *   <li>Client connects via STOMP WebSocket
 *   <li>Client subscribes to a TM topic
 *   <li>Client creates a TranslationUnit via the use case
 *   <li>Use case publishes event to EventBus
 *   <li>EventBusSubscriber receives event and broadcasts to WebSocket
 *   <li>Client receives the WebSocket notification
 * </ol>
 *
 * <p>In desktop mode, this tests the entire flow with in-process event bus and in-process gRPC.
 */
@BaseDesktopIntegrationTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class RealtimeEventFlowIntegrationTest {

  @TempDir
  @SuppressWarnings("NullAway.Init")
  static Path tempDir;

  @LocalServerPort private int port;

  @Autowired private TranslationMemoryRepository tmRepository;
  @Autowired private CreateTranslationUnits createTranslationUnits;
  @Autowired private Environment environment;

  private WebSocketStompClient stompClient;
  private StompSession stompSession;
  private TranslationMemory testTm;
  private ThreadPoolTaskScheduler taskScheduler;

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "catnib.datasource.contexts.editor-service.url",
        () -> "jdbc:sqlite:" + tempDir.resolve("editor.db"));
    registry.add(
        "catnib.datasource.contexts.tm-service.url",
        () -> "jdbc:sqlite:" + tempDir.resolve("tm.db"));
  }

  @BeforeEach
  void setUp() throws Exception {
    // Create and save a test TM (tenant ID is set automatically via @WithDefaultSecurityContext)
    testTm = new TranslationMemory("Test TM", "en", Set.of("ja", "ko"));
    testTm = tmRepository.save(testTm);

    // Set up STOMP WebSocket client with Jackson message converter (with Java 8 time support)
    stompClient = new WebSocketStompClient(new StandardWebSocketClient());
    // JacksonJsonMessageConverter auto-discovers JavaTimeModule from classpath
    stompClient.setMessageConverter(new JacksonJsonMessageConverter());
    taskScheduler = new ThreadPoolTaskScheduler();
    taskScheduler.setThreadNamePrefix("stomp-receipts-");
    taskScheduler.initialize();
    stompClient.setTaskScheduler(taskScheduler);
    stompClient.setReceiptTimeLimit(3_000);

    // Connect to WebSocket endpoint
    String url = "ws://localhost:" + port + "/ws";
    stompSession =
        stompClient
            .connectAsync(
                url,
                new StompSessionHandlerAdapter() {
                  @Override
                  public void handleException(
                      StompSession session,
                      @Nullable StompCommand command,
                      StompHeaders headers,
                      byte[] payload,
                      Throwable exception) {
                    throw new RuntimeException(exception);
                  }
                })
            .get(5, TimeUnit.SECONDS);
    stompSession.setAutoReceipt(true);
  }

  @Test
  @DisplayName("Runtime disables Open Session In View")
  void runtimeDisablesOpenInView() {
    assertThat(environment.getProperty("spring.jpa.open-in-view", Boolean.class)).isFalse();
  }

  @AfterEach
  void tearDown() {
    if (stompSession != null && stompSession.isConnected()) {
      stompSession.disconnect();
    }
    if (stompClient != null) {
      stompClient.stop();
    }
    if (taskScheduler != null) {
      taskScheduler.shutdown();
    }
  }

  @Test
  @DisplayName("Creating TU publishes event that client receives via WebSocket")
  void endToEndEventFlow() throws Exception {
    // Setup: Subscribe to TM topic
    String tmId = testTm.getId().toString();
    BlockingQueue<TranslationUnitCreatedMessage> receivedMessages = new LinkedBlockingQueue<>();

    subscribeAndAwait(
        "/topic/tm/" + tmId,
        new StompFrameHandler() {
          @Override
          public Type getPayloadType(StompHeaders headers) {
            return TranslationUnitCreatedMessage.class;
          }

          @Override
          public void handleFrame(StompHeaders headers, @Nullable Object payload) {
            if (payload != null) {
              receivedMessages.add((TranslationUnitCreatedMessage) payload);
            }
          }
        });

    // Act: Create a translation unit
    CreateTranslationUnitsCommand command =
        new CreateTranslationUnitsCommand(
            List.of(
                new TranslationUnitInput(
                    "en", "Hello, world!", Set.of(new VariantInput("ja", "こんにちは、世界！")))));

    createTranslationUnits.execute(testTm.getId(), command);

    // Assert: Receive the event via WebSocket
    TranslationUnitCreatedMessage message = receivedMessages.poll(5, TimeUnit.SECONDS);
    assertThat(message).isNotNull();
    assertThat(message.tmId()).isEqualTo(tmId);
    assertThat(message.sourceLang()).isEqualTo("en");
    assertThat(message.sourceSeg()).isEqualTo("Hello, world!");
  }

  @Test
  @DisplayName("Multiple subscriptions receive same event")
  void multipleSubscriptionsReceiveEvent() throws Exception {
    String tmId = testTm.getId().toString();
    BlockingQueue<TranslationUnitCreatedMessage> subscriber1 = new LinkedBlockingQueue<>();
    BlockingQueue<TranslationUnitCreatedMessage> subscriber2 = new LinkedBlockingQueue<>();

    // Two subscriptions to same topic
    subscribeAndAwait(
        "/topic/tm/" + tmId,
        new StompFrameHandler() {
          @Override
          public Type getPayloadType(StompHeaders headers) {
            return TranslationUnitCreatedMessage.class;
          }

          @Override
          public void handleFrame(StompHeaders headers, @Nullable Object payload) {
            if (payload != null) {
              subscriber1.add((TranslationUnitCreatedMessage) payload);
            }
          }
        });

    subscribeAndAwait(
        "/topic/tm/" + tmId,
        new StompFrameHandler() {
          @Override
          public Type getPayloadType(StompHeaders headers) {
            return TranslationUnitCreatedMessage.class;
          }

          @Override
          public void handleFrame(StompHeaders headers, @Nullable Object payload) {
            if (payload != null) {
              subscriber2.add((TranslationUnitCreatedMessage) payload);
            }
          }
        });

    // Create TU
    CreateTranslationUnitsCommand command =
        new CreateTranslationUnitsCommand(
            List.of(new TranslationUnitInput("en", "Test", Set.of(new VariantInput("ja", "テスト")))));

    createTranslationUnits.execute(testTm.getId(), command);

    // Both subscribers should receive the event
    TranslationUnitCreatedMessage msg1 = subscriber1.poll(5, TimeUnit.SECONDS);
    TranslationUnitCreatedMessage msg2 = subscriber2.poll(5, TimeUnit.SECONDS);

    assertThat(msg1).isNotNull();
    assertThat(msg2).isNotNull();
    assertThat(msg1.tmId()).isEqualTo(msg2.tmId());
  }

  private void subscribeAndAwait(String destination, StompFrameHandler handler) throws Exception {
    StompHeaders headers = new StompHeaders();
    headers.setDestination(destination);
    headers.setReceipt("sub-" + java.util.UUID.randomUUID());
    StompSession.Subscription subscription = stompSession.subscribe(headers, handler);
    CountDownLatch receiptLatch = new CountDownLatch(1);
    subscription.addReceiptTask(receiptLatch::countDown);
    subscription.addReceiptLostTask(() -> receiptLatch.countDown());
    assertThat(receiptLatch.await(4, TimeUnit.SECONDS))
        .as("Subscription receipt for %s", destination)
        .isTrue();
  }
}
