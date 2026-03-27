package com.catnib.poc.platform.cache.redis;

import com.catnib.poc.platform.cache.exception.CacheConnectionException;
import com.catnib.poc.platform.cache.exception.CacheException;
import java.util.function.Supplier;

/** Shared Redis command execution wrappers for cache-related adapters. */
public final class RedisCommandSupport {

  private RedisCommandSupport() {}

  public static <T> T execute(String operation, Supplier<T> operationCall) {
    try {
      return operationCall.get();
    } catch (CacheException cacheException) {
      throw cacheException;
    } catch (RuntimeException runtimeException) {
      throw new CacheConnectionException("Redis operation failed: " + operation, runtimeException);
    }
  }

  public static void run(String operation, Runnable operationCall) {
    execute(
        operation,
        () -> {
          operationCall.run();
          return null;
        });
  }
}
