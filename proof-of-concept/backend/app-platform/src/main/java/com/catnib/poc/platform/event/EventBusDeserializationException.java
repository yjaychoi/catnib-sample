package com.catnib.poc.platform.event;

public class EventBusDeserializationException extends RuntimeException {
  public EventBusDeserializationException(String message, Throwable cause) {
    super(message, cause);
  }
}
