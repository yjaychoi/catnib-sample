package com.catnib.poc.platform.ratelimit;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Configuration for distributed rate-limit buckets. */
@Validated
@ConfigurationProperties(prefix = "catnib.ratelimit")
public class RateLimitProperties {

  @NotNull @Valid private Bucket api = new Bucket(100, 50);
  @NotNull @Valid private Bucket websocketHandshake = new Bucket(10, 5);
  @NotNull @Valid private Bucket websocketHandshakeIp = new Bucket(10, 5);
  @NotNull @Valid private Bucket websocketHandshakeAuthFailure = new Bucket(10, 5);
  @NotNull @Valid private Bucket websocketConnect = new Bucket(10, 5);
  @NotNull @Valid private Bucket websocketConnectAuthFailure = new Bucket(10, 5);
  @NotNull @Valid private Bucket websocketSubscribe = new Bucket(30, 20);
  @NotNull @Valid private Bucket websocketSend = new Bucket(30, 20);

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

  public Bucket getWebsocketHandshakeAuthFailure() {
    return websocketHandshakeAuthFailure;
  }

  public void setWebsocketHandshakeAuthFailure(Bucket websocketHandshakeAuthFailure) {
    this.websocketHandshakeAuthFailure = websocketHandshakeAuthFailure;
  }

  public Bucket getWebsocketConnectAuthFailure() {
    return websocketConnectAuthFailure;
  }

  public void setWebsocketConnectAuthFailure(Bucket websocketConnectAuthFailure) {
    this.websocketConnectAuthFailure = websocketConnectAuthFailure;
  }

  public Bucket getWebsocketSubscribe() {
    return websocketSubscribe;
  }

  public void setWebsocketSubscribe(Bucket websocketSubscribe) {
    this.websocketSubscribe = websocketSubscribe;
  }

  public Bucket getWebsocketSend() {
    return websocketSend;
  }

  public void setWebsocketSend(Bucket websocketSend) {
    this.websocketSend = websocketSend;
  }

  public Bucket bucketForScope(RateLimitScope scope) {
    return switch (scope) {
      case API -> api;
      case WS_HANDSHAKE -> websocketHandshake;
      case WS_HANDSHAKE_IP -> websocketHandshakeIp;
      case WS_HANDSHAKE_AUTH_FAILURE -> websocketHandshakeAuthFailure;
      case WS_CONNECT -> websocketConnect;
      case WS_CONNECT_AUTH_FAILURE -> websocketConnectAuthFailure;
      case WS_SUBSCRIBE -> websocketSubscribe;
      case WS_SEND -> websocketSend;
    };
  }

  /** Token-bucket configuration. */
  public static class Bucket {
    @Positive private int refillPerSecond;
    @Positive private int burst;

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
      long secondsToRefill = Math.max(1, (long) Math.ceil((double) burst / refillPerSecond));
      return Duration.ofSeconds(secondsToRefill + 5);
    }
  }
}
