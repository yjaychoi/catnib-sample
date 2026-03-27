package com.catnib.poc.tm.domain.tu.query;

import com.catnib.poc.platform.pagination.SortDirection;
import com.catnib.poc.platform.search.SearchMode;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/** Transport-neutral match-indices criteria for translation-unit queries. */
public record TranslationUnitMatchCriteria(
    String search,
    SearchMode searchMode,
    List<String> searchTargets,
    @Nullable String filterSearch,
    SearchMode filterSearchMode,
    List<String> filterSearchTargets,
    TranslationUnitSortField sortField,
    SortDirection direction) {

  public TranslationUnitMatchCriteria {
    Objects.requireNonNull(search, "search must not be null");
    if (search.isBlank()) {
      throw new IllegalArgumentException("search must not be blank");
    }
    Objects.requireNonNull(searchMode, "searchMode must not be null");
    searchTargets =
        List.copyOf(Objects.requireNonNull(searchTargets, "searchTargets must not be null"));
    Objects.requireNonNull(filterSearchMode, "filterSearchMode must not be null");
    filterSearchTargets =
        List.copyOf(
            Objects.requireNonNull(filterSearchTargets, "filterSearchTargets must not be null"));
    Objects.requireNonNull(sortField, "sortField must not be null");
    Objects.requireNonNull(direction, "direction must not be null");
  }

  public boolean hasFilter() {
    return filterSearch != null;
  }
}
