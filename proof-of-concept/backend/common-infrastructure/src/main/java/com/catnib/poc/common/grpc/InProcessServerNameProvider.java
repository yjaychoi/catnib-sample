package com.catnib.poc.common.grpc;

import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Provides a consistent server name for in-process gRPC communication in desktop mode.
 *
 * <p>In desktop mode, services communicate via in-process gRPC channels rather than network
 * sockets. This provider ensures both the server (tm-service) and client (editor-service,
 * realtime-hub) use the same server name.
 *
 * <p>Each instance generates a unique server name to support running multiple Spring contexts
 * concurrently in IDE test runners. The name includes a UUID suffix to avoid "name already
 * registered" errors when multiple test contexts start in the same JVM.
 *
 * @see GrpcServerNames#TM_SERVICE
 */
@Component
public class InProcessServerNameProvider {

  private final String serverName;

  public InProcessServerNameProvider() {
    // Generate unique name per instance to support multiple test contexts in same JVM
    this.serverName =
        GrpcServerNames.TM_SERVICE + "-" + UUID.randomUUID().toString().substring(0, 8);
  }

  /**
   * Returns the server name for in-process gRPC communication.
   *
   * @return the server name used by both InProcessServerBuilder and InProcessChannelBuilder
   */
  public String getServerName() {
    return serverName;
  }
}
