package com.catnib.poc.common.ratelimit;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuration for distributed rate-limit buckets. */
@ConfigurationProperties(prefix = "catnib.ratelimit")
public class RateLimitProperties {

  private Bucket api = new Bucket(100, 50);
  private Bucket websocketHandshake = new Bucket(10, 5);
  private Bucket websocketHandshakeIp = new Bucket(10, 5);
  private Bucket websocketConnect = new Bucket(10, 5);
  private Bucket websocketSubscribe = new Bucket(30, 20);

  public Bucket getApi() {
    return api;
  }

  public void setApi(Bucket api) {
    this.api = api;
  }

  public Bucket getWebsocketHandshake() {
    return websocketHandshake;
  }

  public void setWebsocketHandshake(Bucket websocketHandshake) {
    this.websocketHandshake = websocketHandshake;
  }

  public Bucket getWebsocketHandshakeIp() {
    return websocketHandshakeIp;
  }

  public void setWebsocketHandshakeIp(Bucket websocketHandshakeIp) {
    this.websocketHandshakeIp = websocketHandshakeIp;
  }

  public Bucket getWebsocketConnect() {
    return websocketConnect;
  }

  public void setWebsocketConnect(Bucket websocketConnect) {
    this.websocketConnect = websocketConnect;
  }

  public Bucket getWebsocketSubscribe() {
    return websocketSubscribe;
  }

  public void setWebsocketSubscribe(Bucket websocketSubscribe) {
    this.websocketSubscribe = websocketSubscribe;
  }

  public Bucket bucketForScope(String scope) {
    return switch (scope) {
      case RateLimitScopes.API -> api;
      case RateLimitScopes.WS_HANDSHAKE -> websocketHandshake;
      case RateLimitScopes.WS_HANDSHAKE_IP -> websocketHandshakeIp;
      case RateLimitScopes.WS_CONNECT -> websocketConnect;
      case RateLimitScopes.WS_SUBSCRIBE -> websocketSubscribe;
      default -> api;
    };
  }

  /** Token-bucket configuration. */
  public static class Bucket {
    private int refillPerSecond;
    private int burst;

    public Bucket() {
      this(100, 50);
    }

    public Bucket(int refillPerSecond, int burst) {
      this.refillPerSecond = refillPerSecond;
      this.burst = burst;
    }

    public int getRefillPerSecond() {
      return refillPerSecond;
    }

    public void setRefillPerSecond(int refillPerSecond) {
      this.refillPerSecond = refillPerSecond;
    }

    public int getBurst() {
      return burst;
    }

    public void setBurst(int burst) {
      this.burst = burst;
    }

    /** Keeps bucket state around long enough to preserve burst/refill continuity. */
    public Duration ttl() {
      if (refillPerSecond <= 0) {
        return Duration.ofMinutes(1);
      }
      long secondsToRefill = Math.max(1, (long) Math.ceil((double) burst / refillPerSecond));
      return Duration.ofSeconds(secondsToRefill + 5);
    }
  }
}
