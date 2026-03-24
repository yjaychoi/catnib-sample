package com.catnib.poc.desktop.config;

/** Typed startup failure for supported-platform SQLean resource and extraction errors. */
public final class SqleanExtensionLoadException extends IllegalStateException {

  public SqleanExtensionLoadException(String message) {
    super(message);
  }

  public SqleanExtensionLoadException(String message, Throwable cause) {
    super(message, cause);
  }
}
