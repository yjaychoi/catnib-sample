package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import com.catnib.poc.realtime.dto.RealtimeMessage;
import com.catnib.poc.realtime.dto.TranslationUnitCreatedPayload;
import com.catnib.poc.realtime.event.TranslationUnitFanoutProperties;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand;
import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand.TranslationUnitInput;
import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand.VariantInput;
import com.catnib.poc.tm.usecase.tu.CreateTranslationUnits;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

@BaseDesktopIntegrationTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "catnib.realtime.fanout.max-attempts=2",
      "catnib.realtime.fanout.initial-backoff=25ms",
      "catnib.realtime.fanout.max-backoff=25ms",
      "catnib.realtime.fanout.multiplier=1.0"
    })
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class RealtimeFanoutDurabilityIntegrationTest {

  @TempDir
  @SuppressWarnings("NullAway.Init")
  static Path tempDir;

  @LocalServerPort private int port;

  @Autowired private TranslationMemoryRepository tmRepository;
  @Autowired private CreateTranslationUnits createTranslationUnits;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private TranslationUnitFanoutProperties fanoutProperties;

  @SuppressWarnings("UnusedVariable")
  @MockitoSpyBean
  private SimpMessagingTemplate messagingTemplate;

  private WebSocketStompClient stompClient;
  private StompSession stompSession;
  private ThreadPoolTaskScheduler taskScheduler;
  private TranslationMemory testTm;

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "catnib.datasource.contexts.editor-service.url",
        () -> "jdbc:sqlite:" + tempDir.resolve("editor.db"));
    registry.add(
        "catnib.datasource.contexts.tm-service.url",
        () -> "jdbc:sqlite:" + tempDir.resolve("tm.db"));
    registry.add(
        "catnib.realtime.fanout.desktop-dead-letter-path", () -> deadLetterPath().toString());
  }

  @BeforeEach
  void setUp() throws Exception {
    reset(messagingTemplate);
    Files.deleteIfExists(deadLetterPath());

    testTm = tmRepository.save(new TranslationMemory("Durability TM", "en", Set.of("ja", "ko")));

    stompClient = new WebSocketStompClient(new StandardWebSocketClient());
    stompClient.setMessageConverter(new JacksonJsonMessageConverter());
    taskScheduler = new ThreadPoolTaskScheduler();
    taskScheduler.setThreadNamePrefix("stomp-fanout-durability-");
    taskScheduler.initialize();
    stompClient.setTaskScheduler(taskScheduler);
    stompClient.setReceiptTimeLimit(3_000);

    stompSession =
        stompClient
            .connectAsync(
                "ws://localhost:" + port + "/ws",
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

  @AfterEach
  void tearDown() throws Exception {
    reset(messagingTemplate);
    if (stompSession != null && stompSession.isConnected()) {
      stompSession.disconnect();
    }
    if (stompClient != null) {
      stompClient.stop();
    }
    if (taskScheduler != null) {
      taskScheduler.shutdown();
    }
    Files.deleteIfExists(deadLetterPath());
  }

  @Test
  @DisplayName(
      "Desktop fan-out retries a transient send failure and still reaches WebSocket clients")
  void retriesTransientFailureThenPublishesToWebSocket() throws Exception {
    String destination = "/topic/tm/" + testTm.getId();
    BlockingQueue<RealtimeMessage> receivedMessages = new LinkedBlockingQueue<>();
    AtomicInteger attempts = new AtomicInteger();

    subscribeAndAwait(
        destination,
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

    doAnswer(
            invocation -> {
              if (attempts.getAndIncrement() == 0) {
                throw new MessagingException("synthetic transient failure");
              }
              return invocation.callRealMethod();
            })
        .when(messagingTemplate)
        .convertAndSend(eq(destination), isA(RealtimeMessage.class));

    createTranslationUnits.execute(testTm.getId(), command("retry-success"));

    RealtimeMessage message = receivedMessages.poll(5, TimeUnit.SECONDS);
    assertThat(message).isNotNull();
    assertThat(message.payload()).isInstanceOf(TranslationUnitCreatedPayload.class);
    TranslationUnitCreatedPayload payload = (TranslationUnitCreatedPayload) message.payload();
    assertThat(payload.tmId()).isEqualTo(testTm.getId().toString());
    assertThat(payload.sourceSeg()).isEqualTo("retry-success");
    verify(messagingTemplate, timeout(5_000).times(2))
        .convertAndSend(eq(destination), isA(RealtimeMessage.class));
    assertThat(Files.exists(fanoutProperties.getDesktopDeadLetterPath())).isFalse();
  }

  @Test
  @DisplayName("Desktop fan-out persists a dead-letter record after retry exhaustion")
  void persistentFailureWritesDeadLetterRecord() throws Exception {
    String destination = "/topic/tm/" + testTm.getId();
    doThrow(new MessagingException("synthetic persistent failure"))
        .when(messagingTemplate)
        .convertAndSend(eq(destination), isA(RealtimeMessage.class));

    createTranslationUnits.execute(testTm.getId(), command("dead-letter-seg"));

    JsonNode record = objectMapper.readTree(awaitFirstDeadLetterLine());
    assertThat(record.path("destination").asText()).isEqualTo(destination);
    assertThat(record.path("attemptCount").asInt()).isEqualTo(2);
    assertThat(record.path("failureClassification").asText()).isEqualTo("SEND_FAILURE");
    assertThat(record.path("envelope").path("translationUnitCreated").path("sourceSeg").asText())
        .isEqualTo("dead-letter-seg");
    assertThat(record.path("hubInstanceId").asText()).isNotBlank();
    verify(messagingTemplate, timeout(5_000).times(2))
        .convertAndSend(eq(destination), isA(RealtimeMessage.class));
  }

  private void subscribeAndAwait(String destination, StompFrameHandler handler) throws Exception {
    StompHeaders headers = new StompHeaders();
    headers.setDestination(destination);
    headers.setReceipt("sub-" + UUID.randomUUID());
    StompSession.Subscription subscription = stompSession.subscribe(headers, handler);
    CountDownLatch receiptLatch = new CountDownLatch(1);
    subscription.addReceiptTask(receiptLatch::countDown);
    subscription.addReceiptLostTask(receiptLatch::countDown);
    assertThat(receiptLatch.await(4, TimeUnit.SECONDS)).isTrue();
  }

  private String awaitFirstDeadLetterLine() throws Exception {
    for (int attempt = 0; attempt < 50; attempt++) {
      if (Files.exists(deadLetterPath())) {
        List<String> lines = Files.readAllLines(deadLetterPath());
        if (!lines.isEmpty()) {
          return lines.getFirst();
        }
      }
      Thread.sleep(100L);
    }
    throw new AssertionError("Timed out waiting for dead-letter record at " + deadLetterPath());
  }

  private CreateTranslationUnitsCommand command(String sourceSeg) {
    return new CreateTranslationUnitsCommand(
        List.of(
            new TranslationUnitInput(
                "en", sourceSeg, Set.of(new VariantInput("ja", "variant-" + sourceSeg)))));
  }

  private static Path deadLetterPath() {
    return tempDir.resolve("realtime-fanout-dead-letter.jsonl");
  }
}
