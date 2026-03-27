package com.catnib.poc.platform.event;

public class EventBusSchemaException extends RuntimeException {
  public EventBusSchemaException(String message) {
    super(message);
  }

  public EventBusSchemaException(String message, Throwable cause) {
    super(message, cause);
  }
}
