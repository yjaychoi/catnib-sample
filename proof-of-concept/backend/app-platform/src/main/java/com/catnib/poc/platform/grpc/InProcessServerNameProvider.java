package com.catnib.poc.platform.grpc;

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

  private final String tmServerName;
  private final String editorServerName;
  private final String documentIoServerName;

  public InProcessServerNameProvider() {
    String suffix = UUID.randomUUID().toString().substring(0, 8);
    this.tmServerName = GrpcServerNames.TM_SERVICE + "-" + suffix;
    this.editorServerName = GrpcServerNames.EDITOR_SERVICE + "-" + suffix;
    this.documentIoServerName = GrpcServerNames.DOCUMENT_IO_SERVICE + "-" + suffix;
  }

  /**
   * Returns the server name for in-process gRPC communication.
   *
   * @return the server name used by both InProcessServerBuilder and InProcessChannelBuilder
   */
  public String getServerName() {
    return tmServerName;
  }

  /** Returns the TM in-process server name. */
  public String getTmServerName() {
    return tmServerName;
  }

  /** Returns the editor in-process server name. */
  public String getEditorServerName() {
    return editorServerName;
  }

  /** Returns the document-io in-process server name. */
  public String getDocumentIoServerName() {
    return documentIoServerName;
  }
}
