package com.catnib.poc.editor.domain.document.query;

import com.catnib.poc.platform.pagination.SortDirection;
import com.catnib.poc.platform.search.SearchMode;
import org.jspecify.annotations.Nullable;

/** Transport-neutral criteria for paged document-segment browsing. */
public record DocumentSegmentListCriteria(
    int offset,
    int limit,
    DocumentSegmentSortField sortField,
    SortDirection direction,
    @Nullable String filter,
    SearchMode filterMode) {

  public DocumentSegmentListCriteria {
    filter = normalize(filter);
  }

  private static @Nullable String normalize(@Nullable String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }
}
