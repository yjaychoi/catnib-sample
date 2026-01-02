package com.catnib.poc.common.cache.exception;

/**
 * Exception thrown when Redis WAIT command fails to reach required replica count.
 *
 * <p>This indicates that the write was accepted by the primary but not replicated to the required
 * number of replicas within the timeout period.
 */
public class CacheReplicationException extends CacheException {

  public CacheReplicationException(String message) {
    super(message);
  }

  public CacheReplicationException(String message, Throwable cause) {
    super(message, cause);
  }
}
