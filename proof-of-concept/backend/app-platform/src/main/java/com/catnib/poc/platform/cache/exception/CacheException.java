package com.catnib.poc.platform.cache.exception;

/** Base exception for cache operations. */
public class CacheException extends RuntimeException {

  public CacheException(String message) {
    super(message);
  }

  public CacheException(String message, Throwable cause) {
    super(message, cause);
  }
}
