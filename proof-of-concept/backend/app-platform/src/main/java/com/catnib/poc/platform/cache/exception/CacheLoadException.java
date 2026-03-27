package com.catnib.poc.platform.cache.exception;

/** Exception thrown when cache loader execution fails due to cache infrastructure conditions. */
public class CacheLoadException extends CacheException {

  public CacheLoadException(String message) {
    super(message);
  }

  public CacheLoadException(String message, Throwable cause) {
    super(message, cause);
  }
}
