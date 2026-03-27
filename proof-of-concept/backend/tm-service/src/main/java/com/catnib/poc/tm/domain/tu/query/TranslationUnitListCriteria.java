package com.catnib.poc.tm.domain.tu.query;

import com.catnib.poc.platform.pagination.SortDirection;
import com.catnib.poc.platform.search.SearchMode;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/** Transport-neutral list criteria for translation-unit queries. */
public record TranslationUnitListCriteria(
    int offset,
    int limit,
    TranslationUnitSortField sortField,
    SortDirection direction,
    @Nullable String search,
    SearchMode searchMode,
    List<String> searchTargets) {

  public static final String SEARCH_TARGET_SOURCE = "SOURCE_SEG";

  public TranslationUnitListCriteria {
    if (offset < 0) {
      throw new IllegalArgumentException("offset must be non-negative");
    }
    if (limit <= 0) {
      throw new IllegalArgumentException("limit must be positive");
    }
    Objects.requireNonNull(sortField, "sortField must not be null");
    Objects.requireNonNull(direction, "direction must not be null");
    Objects.requireNonNull(searchMode, "searchMode must not be null");
    searchTargets =
        List.copyOf(Objects.requireNonNull(searchTargets, "searchTargets must not be null"));
  }
}
