package com.catnib.poc.documentio.okapi;

public final class AnchorKeys {

  public static final String PARENT_RESOURCE_TYPE_TEXT_UNIT = "TEXT_UNIT";
  public static final String PARENT_RESOURCE_TYPE_DOCUMENT_PART = "DOCUMENT_PART";
  public static final String PARENT_RESOURCE_TYPE_UNKNOWN = "UNKNOWN";

  private AnchorKeys() {}

  public static String from(
      String subdocumentName,
      String tuId,
      String parentResourceId,
      String parentResourceType,
      boolean referent) {
    return String.join(
        "|",
        nullSafe(subdocumentName),
        nullSafe(tuId),
        nullSafe(parentResourceId),
        nullSafe(parentResourceType),
        Boolean.toString(referent));
  }

  private static String nullSafe(String value) {
    return value == null ? "" : value;
  }
}
