package com.catnib.poc.platform.cache.exception;

/** Exception thrown when cache value serialization or deserialization fails. */
public class CacheSerializationException extends CacheException {

  public CacheSerializationException(String message) {
    super(message);
  }

  public CacheSerializationException(String message, Throwable cause) {
    super(message, cause);
  }
}
