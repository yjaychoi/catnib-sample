package com.catnib.poc.platform.cache.exception;

/** Exception thrown when cache connection fails. */
public class CacheConnectionException extends CacheException {

  public CacheConnectionException(String message) {
    super(message);
  }

  public CacheConnectionException(String message, Throwable cause) {
    super(message, cause);
  }
}
