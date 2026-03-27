package com.catnib.poc.platform.storage.transfer;

import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "catnib.storage.transfer")
public record BlobTransferProperties(
    @Nullable Duration descriptorTtl, @Nullable Duration multipartSessionTtl) {

  public BlobTransferProperties {
    descriptorTtl = descriptorTtl == null ? Duration.ofMinutes(15) : descriptorTtl;
    multipartSessionTtl =
        multipartSessionTtl == null ? Duration.ofMinutes(30) : multipartSessionTtl;
  }

  public Duration resolvedDescriptorTtl() {
    return java.util.Objects.requireNonNull(descriptorTtl);
  }

  public Duration resolvedMultipartSessionTtl() {
    return java.util.Objects.requireNonNull(multipartSessionTtl);
  }
}
