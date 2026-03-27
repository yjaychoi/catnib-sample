package com.catnib.poc.platform.grpc;

import io.grpc.Metadata;

public final class GrpcMetadataKeys {
  public static final Metadata.Key<String> TENANT_ID =
      Metadata.Key.of("x-tenant-id", Metadata.ASCII_STRING_MARSHALLER);
  public static final Metadata.Key<String> USER_ID =
      Metadata.Key.of("x-user-id", Metadata.ASCII_STRING_MARSHALLER);
  public static final Metadata.Key<String> AUTHORITY =
      Metadata.Key.of("x-authority", Metadata.ASCII_STRING_MARSHALLER);

  private GrpcMetadataKeys() {
    // Utility class
  }
}
