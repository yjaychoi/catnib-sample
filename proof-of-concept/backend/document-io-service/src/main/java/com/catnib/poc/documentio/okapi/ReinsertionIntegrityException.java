package com.catnib.poc.documentio.okapi;

public class ReinsertionIntegrityException extends RuntimeException {

  public ReinsertionIntegrityException(String message) {
    super(message);
  }

  public ReinsertionIntegrityException(String message, Throwable cause) {
    super(message, cause);
  }
}
