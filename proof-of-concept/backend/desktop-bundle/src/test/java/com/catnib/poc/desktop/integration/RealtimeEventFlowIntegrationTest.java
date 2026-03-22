package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.authz.ResourceType;
import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import com.catnib.poc.realtime.dto.RealtimeEventType;
import com.catnib.poc.realtime.dto.RealtimeMessage;
import com.catnib.poc.realtime.dto.TranslationUnitCreatedPayload;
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
    BlockingQueue<RealtimeMessage> receivedMessages = new LinkedBlockingQueue<>();

    subscribeAndAwait(
        "/topic/tm/" + tmId,
        new StompFrameHandler() {
          @Override
          public Type getPayloadType(StompHeaders headers) {
            return RealtimeMessage.class;
          }

          @Override
          public void handleFrame(StompHeaders headers, @Nullable Object payload) {
            if (payload != null) {
              receivedMessages.add((RealtimeMessage) payload);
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
    RealtimeMessage message = receivedMessages.poll(5, TimeUnit.SECONDS);
    assertThat(message).isNotNull();
    assertThat(message.type()).isEqualTo(RealtimeEventType.TRANSLATION_UNIT_CREATED);
    assertThat(message.resourceType()).isEqualTo(ResourceType.TRANSLATION_MEMORY);
    assertThat(message.resourceId()).isEqualTo(tmId);
    assertThat(message.payload()).isInstanceOf(TranslationUnitCreatedPayload.class);
    TranslationUnitCreatedPayload payload = (TranslationUnitCreatedPayload) message.payload();
    assertThat(payload.tmId()).isEqualTo(tmId);
    assertThat(payload.sourceLang()).isEqualTo("en");
    assertThat(payload.sourceSeg()).isEqualTo("Hello, world!");
  }

  @Test
  @DisplayName("Multiple subscriptions receive same event")
  void multipleSubscriptionsReceiveEvent() throws Exception {
    String tmId = testTm.getId().toString();
    BlockingQueue<RealtimeMessage> subscriber1 = new LinkedBlockingQueue<>();
    BlockingQueue<RealtimeMessage> subscriber2 = new LinkedBlockingQueue<>();

    // Two subscriptions to same topic
    subscribeAndAwait(
        "/topic/tm/" + tmId,
        new StompFrameHandler() {
          @Override
          public Type getPayloadType(StompHeaders headers) {
            return RealtimeMessage.class;
          }

          @Override
          public void handleFrame(StompHeaders headers, @Nullable Object payload) {
            if (payload != null) {
              subscriber1.add((RealtimeMessage) payload);
            }
          }
        });

    subscribeAndAwait(
        "/topic/tm/" + tmId,
        new StompFrameHandler() {
          @Override
          public Type getPayloadType(StompHeaders headers) {
            return RealtimeMessage.class;
          }

          @Override
          public void handleFrame(StompHeaders headers, @Nullable Object payload) {
            if (payload != null) {
              subscriber2.add((RealtimeMessage) payload);
            }
          }
        });

    // Create TU
    CreateTranslationUnitsCommand command =
        new CreateTranslationUnitsCommand(
            List.of(new TranslationUnitInput("en", "Test", Set.of(new VariantInput("ja", "テスト")))));

    createTranslationUnits.execute(testTm.getId(), command);

    // Both subscribers should receive the event
    RealtimeMessage msg1 = subscriber1.poll(5, TimeUnit.SECONDS);
    RealtimeMessage msg2 = subscriber2.poll(5, TimeUnit.SECONDS);

    assertThat(msg1).isNotNull();
    assertThat(msg2).isNotNull();
    assertThat(msg1.type()).isEqualTo(RealtimeEventType.TRANSLATION_UNIT_CREATED);
    assertThat(msg1.resourceId()).isEqualTo(msg2.resourceId());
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
