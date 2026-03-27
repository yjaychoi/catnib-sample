package com.catnib.poc.platform.event;

/** Typed failure for EventBus publish-path errors. */
public class EventBusPublishException extends RuntimeException {

  public EventBusPublishException(String message, Throwable cause) {
    super(message, cause);
  }
}
