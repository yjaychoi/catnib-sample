package com.catnib.poc.tm.dto.tm;

import com.catnib.poc.common.pagination.SortDirection;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/**
 * Query parameters for listing translation memories with keyset pagination.
 *
 * @param sort the field to sort by (null defaults to CREATED_AT)
 * @param dir sort direction (null defaults to DESC)
 * @param limit maximum items to return (clamped to 1-200)
 * @param cursor opaque cursor for keyset pagination (null = first page)
 * @param search optional substring search on name
 * @param includeTotal whether to include total count in response
 */
@Schema(description = "Query parameters for listing translation memories")
public record ListTranslationMemoriesQuery(
    @Schema(description = "Field to sort by", example = "NAME")
        @Nullable TranslationMemorySortField sort,
    @Schema(description = "Sort direction", example = "ASC") @Nullable SortDirection dir,
    @Schema(description = "Maximum items to return (1-200)", example = "50")
        @Nullable Integer limit,
    @Schema(description = "Cursor for pagination") @Nullable String cursor,
    @Schema(description = "Search by name substring") @Nullable String search,
    @Schema(description = "Include total count in response") @Nullable Boolean includeTotal) {

  /** Fields available for sorting. */
  public enum TranslationMemorySortField {
    NAME,
    CREATED_AT
  }

  public static final int DEFAULT_LIMIT = 50;
  public static final int MAX_LIMIT = 200;

  /** Returns the effective sort field, defaulting to CREATED_AT. */
  public TranslationMemorySortField effectiveSort() {
    return sort != null ? sort : TranslationMemorySortField.CREATED_AT;
  }

  /** Returns the effective direction, defaulting to DESC. */
  public SortDirection effectiveDir() {
    return dir != null ? dir : SortDirection.DESC;
  }

  /** Returns the effective limit, clamped to 1-MAX_LIMIT. */
  public int effectiveLimit() {
    if (limit == null) return DEFAULT_LIMIT;
    return Math.max(1, Math.min(limit, MAX_LIMIT));
  }

  /** Returns whether to include total count. */
  public boolean effectiveIncludeTotal() {
    return includeTotal != null && includeTotal;
  }
}
