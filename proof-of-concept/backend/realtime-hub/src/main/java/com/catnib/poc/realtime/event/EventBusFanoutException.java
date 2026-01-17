package com.catnib.poc.realtime.event;

public class EventBusFanoutException extends RuntimeException {
  public EventBusFanoutException(String message, Throwable cause) {
    super(message, cause);
  }
}
