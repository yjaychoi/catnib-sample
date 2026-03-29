package com.catnib.poc.contracts.compatibility;

import com.catnib.poc.contracts.authz.AccessResponse;

/** Fresh-JVM probe that forces protobuf runtime initialization for Java 25 compatibility checks. */
public final class ProtobufCompatibilityProbe {
  private ProtobufCompatibilityProbe() {}

  public static void main(String[] args) throws Exception {
    Class.forName("com.google.protobuf.UnsafeUtil");

    byte[] encoded =
        AccessResponse.newBuilder()
            .setAllowed(true)
            .setReason("java25-probe")
            .build()
            .toByteArray();
    AccessResponse decoded = AccessResponse.parseFrom(encoded);
    if (!decoded.getAllowed()) {
      throw new IllegalStateException("Protobuf compatibility probe failed to round-trip");
    }

    System.out.println("PROTOBUF_COMPATIBILITY_PROBE_COMPLETED");
  }
}
