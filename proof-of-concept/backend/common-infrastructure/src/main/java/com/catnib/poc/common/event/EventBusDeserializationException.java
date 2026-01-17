package com.catnib.poc.common.event;

public class EventBusDeserializationException extends RuntimeException {
  public EventBusDeserializationException(String message, Throwable cause) {
    super(message, cause);
  }
}
