package com.catnib.poc.realtime.infrastructure.session;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.handler.WebSocketHandlerDecoratorFactory;

/** Registers and removes live session handles as WebSocket connections open/close. */
@Component
public class TrackingWebSocketHandlerDecoratorFactory implements WebSocketHandlerDecoratorFactory {

  private final WebSocketSessionHandleRegistry sessionHandleRegistry;

  public TrackingWebSocketHandlerDecoratorFactory(
      WebSocketSessionHandleRegistry sessionHandleRegistry) {
    this.sessionHandleRegistry = sessionHandleRegistry;
  }

  @Override
  public WebSocketHandler decorate(WebSocketHandler handler) {
    return new WebSocketHandlerDecorator(handler) {
      @Override
      public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        sessionHandleRegistry.register(session);
        super.afterConnectionEstablished(session);
      }

      @Override
      public void afterConnectionClosed(WebSocketSession session, CloseStatus closeStatus)
          throws Exception {
        sessionHandleRegistry.unregister(session.getId());
        super.afterConnectionClosed(session, closeStatus);
      }
    };
  }
}
