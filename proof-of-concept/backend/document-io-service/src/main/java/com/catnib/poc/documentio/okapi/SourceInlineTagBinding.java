package com.catnib.poc.documentio.okapi;

public record SourceInlineTagBinding(
    String rawToken,
    Kind kind,
    Shape shape,
    String semanticKey,
    String semanticValue,
    int sourceCodeId) {

  public enum Kind {
    FMT,
    PH,
    CODE
  }

  public enum Shape {
    OPENING,
    SELF_CLOSING
  }
}
