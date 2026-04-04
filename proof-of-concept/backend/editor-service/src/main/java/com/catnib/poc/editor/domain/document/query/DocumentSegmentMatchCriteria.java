package com.catnib.poc.editor.domain.document.query;

import com.catnib.poc.platform.pagination.SortDirection;
import com.catnib.poc.platform.search.SearchMode;
import org.jspecify.annotations.Nullable;

/** Transport-neutral criteria for document-segment match-index queries. */
public record DocumentSegmentMatchCriteria(
    String search,
    SearchMode searchMode,
    @Nullable String filterSearch,
    SearchMode filterSearchMode,
    DocumentSegmentSortField sortField,
    SortDirection direction) {

  public DocumentSegmentMatchCriteria {
    search = normalizeRequired(search);
    filterSearch = normalizeOptional(filterSearch);
  }

  public boolean hasFilter() {
    return filterSearch != null;
  }

  private static String normalizeRequired(String value) {
    String trimmed = value.trim();
    if (trimmed.isEmpty()) {
      throw new IllegalArgumentException("search must not be blank");
    }
    return trimmed;
  }

  private static @Nullable String normalizeOptional(@Nullable String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }
}
