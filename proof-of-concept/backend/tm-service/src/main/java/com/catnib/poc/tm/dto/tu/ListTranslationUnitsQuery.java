package com.catnib.poc.tm.dto.tu;

import com.catnib.poc.common.pagination.SortDirection;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Query parameters for listing translation units with keyset pagination.
 *
 * @param sort the field to sort by (null defaults to CREATED_AT)
 * @param dir sort direction (null defaults to DESC)
 * @param limit maximum items to return (clamped to 1-200)
 * @param cursor opaque cursor for keyset pagination (null = first page)
 * @param search search terms (multiple allowed)
 * @param searchTargets which fields to search (SOURCE_SEG, target language codes)
 * @param includeTotal whether to include total count in response
 */
@Schema(description = "Query parameters for listing translation units")
public record ListTranslationUnitsQuery(
    @Schema(description = "Field to sort by", example = "SOURCE_SEG")
        @Nullable TranslationUnitSortField sort,
    @Schema(description = "Sort direction", example = "ASC") @Nullable SortDirection dir,
    @Schema(description = "Maximum items to return (1-200)", example = "50")
        @Nullable Integer limit,
    @Schema(description = "Cursor for pagination") @Nullable String cursor,
    @Schema(description = "Search terms") @Nullable List<String> search,
    @Schema(description = "Fields to search (SOURCE_SEG or target lang codes like 'ko', 'ja')")
        @Nullable List<String> searchTargets,
    @Schema(description = "Include total count in response") @Nullable Boolean includeTotal) {

  /** Fields available for sorting. */
  public enum TranslationUnitSortField {
    SOURCE_SEG,
    CREATED_AT
  }

  /** Special search target for source segment. */
  public static final String SEARCH_TARGET_SOURCE = "SOURCE_SEG";

  public static final int DEFAULT_LIMIT = 50;
  public static final int MAX_LIMIT = 200;

  /** Returns the effective sort field, defaulting to CREATED_AT. */
  public TranslationUnitSortField effectiveSort() {
    return sort != null ? sort : TranslationUnitSortField.CREATED_AT;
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

  /** Returns effective search targets, defaulting to SOURCE_SEG if search is provided. */
  public List<String> effectiveSearchTargets() {
    if (searchTargets != null && !searchTargets.isEmpty()) {
      return searchTargets;
    }
    // Default to source segment if search is provided but no targets specified
    if (search != null && !search.isEmpty()) {
      return List.of(SEARCH_TARGET_SOURCE);
    }
    return List.of();
  }
}
