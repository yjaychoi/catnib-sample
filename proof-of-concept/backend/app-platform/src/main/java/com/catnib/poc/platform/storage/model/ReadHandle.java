package com.catnib.poc.platform.storage.model;

import java.io.InputStream;

/** Handle for reading blob content with metadata. Implements AutoCloseable for resource cleanup. */
public interface ReadHandle extends AutoCloseable {

  /** Get the input stream for reading blob content. */
  InputStream asInputStream();

  /** Get the metadata for the blob. */
  BlobMetadata metadata();

  @Override
  void close();
}
