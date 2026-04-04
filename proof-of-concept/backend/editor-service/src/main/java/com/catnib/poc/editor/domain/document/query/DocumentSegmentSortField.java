package com.catnib.poc.editor.domain.document.query;

/** Sort fields supported by document-segment browse and match queries. */
public enum DocumentSegmentSortField {
  ORDINAL("ordinal");

  private final String fieldName;

  DocumentSegmentSortField(String fieldName) {
    this.fieldName = fieldName;
  }

  public String fieldName() {
    return fieldName;
  }
}
