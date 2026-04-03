package com.catnib.poc.platform.grpc;

/**
 * Constants for gRPC server names used in in-process communication.
 *
 * <p>These names are used to bind in-process servers and create channels that connect to them
 * within the same JVM.
 */
public final class GrpcServerNames {

  private GrpcServerNames() {
    // Utility class
  }

  /** The in-process server name for the TM service. */
  public static final String TM_SERVICE = "tm-service";

  /** The in-process server name for the Editor service authz server. */
  public static final String EDITOR_SERVICE = "editor-service";

  /** The in-process server name for the Document IO service orchestration server. */
  public static final String DOCUMENT_IO_SERVICE = "document-io-service";
}
