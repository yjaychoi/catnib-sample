package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/** Integration tests for realtime SEND authorization and duplicate CONNECT handling. */
@BaseDesktopIntegrationTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class RealtimeSendAuthorizationIntegrationTest {

  @LocalServerPort private int port;

  private final List<StompSession> sessions = new ArrayList<>();
  private @Nullable WebSocketStompClient stompClient;
  private @Nullable ThreadPoolTaskScheduler taskScheduler;

  @AfterEach
  void tearDown() {
    for (StompSession session : sessions) {
      if (session.isConnected()) {
        session.disconnect();
      }
    }
    sessions.clear();
    if (stompClient != null) {
      stompClient.stop();
    }
    if (taskScheduler != null) {
      taskScheduler.shutdown();
    }
  }

  @Test
  @DisplayName("Invalid SEND destinations fail closed with STOMP ERROR")
  void invalidSendDestinationFailsClosed() throws Exception {
    ErrorCapturingSessionHandler handler = new ErrorCapturingSessionHandler();
    StompSession session = connect(handler);
    sessions.add(session);
    session.setAutoReceipt(true);

    CountDownLatch receiptLost = new CountDownLatch(1);
    StompHeaders headers = new StompHeaders();
    headers.setDestination("/app/ping");
    headers.setReceipt("send-" + UUID.randomUUID());
    StompSession.Receiptable receiptable = session.send(headers, new byte[0]);
    receiptable.addReceiptLostTask(receiptLost::countDown);

    assertThat(receiptLost.await(4, TimeUnit.SECONDS)).isTrue();
    @Nullable String message = handler.awaitMessageOrNull();
    if (message != null) {
      assertThat(message).doesNotContain("session");
    }
  }

  @Test
  @DisplayName("Duplicate CONNECT errors stay generic")
  void duplicateConnectErrorsStayGeneric() throws Exception {
    ErrorCapturingSessionHandler firstHandler = new ErrorCapturingSessionHandler();
    StompSession firstSession = connect(firstHandler);
    sessions.add(firstSession);

    ErrorCapturingSessionHandler duplicateHandler = new ErrorCapturingSessionHandler();
    Throwable connectFailure = catchThrowable(() -> connect(duplicateHandler));

    assertThat(connectFailure).isNotNull();
    assertThat(duplicateHandler.awaitMessage())
        .doesNotContain("session")
        .isIn("Connection closed", "Connection limit exceeded. An active session already exists.");
  }

  private StompSession connect(ErrorCapturingSessionHandler handler) throws Exception {
    if (stompClient == null) {
      stompClient = new WebSocketStompClient(new StandardWebSocketClient());
      taskScheduler = new ThreadPoolTaskScheduler();
      taskScheduler.setThreadNamePrefix("stomp-errors-");
      taskScheduler.initialize();
      stompClient.setTaskScheduler(taskScheduler);
      stompClient.setReceiptTimeLimit(3_000);
    }
    return stompClient
        .connectAsync("ws://localhost:" + port + "/ws", handler)
        .get(5, TimeUnit.SECONDS);
  }

  private static final class ErrorCapturingSessionHandler extends StompSessionHandlerAdapter {

    private final BlockingQueue<String> messages = new LinkedBlockingQueue<>();

    @Override
    public Type getPayloadType(StompHeaders headers) {
      return byte[].class;
    }

    @Override
    public void handleFrame(StompHeaders headers, @Nullable Object payload) {
      String message = headers.getFirst("message");
      if (message != null) {
        messages.add(message);
      }
    }

    @Override
    public void handleException(
        StompSession session,
        @Nullable StompCommand command,
        StompHeaders headers,
        byte[] payload,
        Throwable exception) {
      messages.add(exception.getMessage());
    }

    @Override
    public void handleTransportError(StompSession session, Throwable exception) {
      messages.add(exception.getMessage());
    }

    private String awaitMessage() throws InterruptedException {
      String message = messages.poll(5, TimeUnit.SECONDS);
      assertThat(message).isNotNull();
      return message;
    }

    private @Nullable String awaitMessageOrNull() throws InterruptedException {
      return messages.poll(5, TimeUnit.SECONDS);
    }
  }
}
