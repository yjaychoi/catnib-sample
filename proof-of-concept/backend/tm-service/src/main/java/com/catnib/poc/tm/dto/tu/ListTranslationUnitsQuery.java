package com.catnib.poc.tm.dto.tu;

import com.catnib.poc.common.pagination.SortDirection;
import com.catnib.poc.common.search.SearchMode;
import com.catnib.poc.common.validation.MaxCollectionSize;
import com.catnib.poc.common.validation.SearchTargetToken;
import com.catnib.poc.tm.language.LanguageTagCanonicalizer;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Query parameters for listing translation units with offset pagination.
 *
 * @param offset starting index (0-based, defaults to 0)
 * @param limit maximum items to return (clamped to 1-200)
 * @param sort the field to sort by (null defaults to CREATED_AT)
 * @param dir sort direction (null defaults to DESC)
 * @param search single regex/substring search pattern
 * @param searchTargets which fields to search (SOURCE_SEG, target language codes)
 */
@Schema(description = "Query parameters for listing translation units")
public record ListTranslationUnitsQuery(
    @Schema(description = "Starting index (0-based)", example = "0") @Nullable Integer offset,
    @Schema(description = "Maximum items to return (1-200)", example = "50")
        @Nullable Integer limit,
    @Schema(description = "Field to sort by", example = "SOURCE_SEG")
        @Nullable TranslationUnitSortField sort,
    @Schema(description = "Sort direction", example = "ASC") @Nullable SortDirection dir,
    @Schema(description = "Search pattern (regex checks applied if mode=REGEX)")
        @Nullable String search,
    @Schema(description = "Search matching mode", example = "SUBSTRING_IC")
        @Nullable SearchMode searchMode,
    @Schema(
            description =
                "Fields to search in. Use 'SOURCE_SEG' for source segment, or target language codes (e.g. 'es', 'fr')",
            example = "[\"SOURCE_SEG\"]")
        @Nullable
        @MaxCollectionSize(16)
        List<@SearchTargetToken String> searchTargets) {

  /** Fields available for sorting. */
  public enum TranslationUnitSortField {
    SOURCE_SEG("source_seg"),
    CREATED_AT("created_at");

    private final String columnName;

    TranslationUnitSortField(String columnName) {
      this.columnName = columnName;
    }

    public String columnName() {
      return columnName;
    }
  }

  /** Special search target for source segment. */
  public static final String SEARCH_TARGET_SOURCE = "SOURCE_SEG";

  public static final int DEFAULT_OFFSET = 0;
  public static final int DEFAULT_LIMIT = 50;
  public static final int MAX_LIMIT = 200;

  /** Returns the effective offset, defaulting to 0. */
  public int effectiveOffset() {
    return offset != null ? Math.max(0, offset) : DEFAULT_OFFSET;
  }

  /** Returns the effective limit, clamped to 1-MAX_LIMIT. */
  public int effectiveLimit() {
    if (limit == null) return DEFAULT_LIMIT;
    return Math.max(1, Math.min(limit, MAX_LIMIT));
  }

  /** Returns the effective sort field, defaulting to CREATED_AT. */
  public TranslationUnitSortField effectiveSort() {
    return sort != null ? sort : TranslationUnitSortField.CREATED_AT;
  }

  /** Returns the effective direction, defaulting to DESC. */
  public SortDirection effectiveDir() {
    return dir != null ? dir : SortDirection.DESC;
  }

  /** Returns effective search targets, defaulting to SOURCE_SEG if search is provided. */
  public List<String> effectiveSearchTargets() {
    if (searchTargets != null && !searchTargets.isEmpty()) {
      return normalizeTargets(searchTargets);
    }
    // Default to source segment if search is provided but no targets specified
    if (search != null && !search.isBlank()) {
      return List.of(SEARCH_TARGET_SOURCE);
    }
    return List.of();
  }

  /** Returns effective search mode, defaulting to SUBSTRING_IC. */
  public SearchMode effectiveMode() {
    return searchMode != null ? searchMode : SearchMode.SUBSTRING_IC;
  }

  private List<String> normalizeTargets(List<String> targets) {
    LinkedHashSet<String> normalized = new LinkedHashSet<>();
    for (String target : targets) {
      normalized.add(normalizeTarget(target));
    }
    return List.copyOf(new ArrayList<>(normalized));
  }

  private String normalizeTarget(String target) {
    if (SEARCH_TARGET_SOURCE.equalsIgnoreCase(target)) {
      return SEARCH_TARGET_SOURCE;
    }
    return LanguageTagCanonicalizer.canonicalize(target);
  }
}
