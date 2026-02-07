package com.catnib.poc.realtime.infrastructure.connection;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** WebSocket connection-lease settings. */
@ConfigurationProperties(prefix = "catnib.websocket.connection-lease")
public class WebSocketLeaseProperties {

  private Duration ttl = Duration.ofMinutes(5);
  private Duration refreshInterval = Duration.ofSeconds(30);
  private boolean enforceActiveSession = true;

  public Duration getTtl() {
    return ttl;
  }

  public void setTtl(Duration ttl) {
    this.ttl = ttl;
  }

  public Duration getRefreshInterval() {
    return refreshInterval;
  }

  public void setRefreshInterval(Duration refreshInterval) {
    this.refreshInterval = refreshInterval;
  }

  public boolean isEnforceActiveSession() {
    return enforceActiveSession;
  }

  public void setEnforceActiveSession(boolean enforceActiveSession) {
    this.enforceActiveSession = enforceActiveSession;
  }
}
