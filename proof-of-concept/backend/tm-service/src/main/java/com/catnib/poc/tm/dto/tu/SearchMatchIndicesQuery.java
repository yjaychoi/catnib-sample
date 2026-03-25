package com.catnib.poc.tm.dto.tu;

import com.catnib.poc.common.pagination.SortDirection;
import com.catnib.poc.common.search.SearchMode;
import com.catnib.poc.common.validation.MaxCollectionSize;
import com.catnib.poc.common.validation.SearchTargetToken;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitListCriteria;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitSortField;
import com.catnib.poc.tm.language.LanguageTagCanonicalizer;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Query parameters for finding match indices within translation units.
 *
 * <p>Supports two-stage filtering: 1. Apply filter to get base dataset 2. Search within filtered
 * dataset for matches
 *
 * @param search search pattern (REQUIRED)
 * @param searchMode search matching mode (defaults to SUBSTRING_IC)
 * @param searchTargets fields to search (defaults to SOURCE_SEG)
 * @param filterSearch optional filter pattern to apply before searching
 * @param filterSearchMode filter matching mode (defaults to SUBSTRING_IC)
 * @param filterSearchTargets fields to filter (defaults to SOURCE_SEG)
 * @param sort field to sort by (null defaults to CREATED_AT)
 * @param dir sort direction (null defaults to DESC)
 */
@Schema(description = "Query parameters for finding translation unit match indices")
public record SearchMatchIndicesQuery(
    @Schema(
            description = "Search pattern (regex checks applied if searchMode=REGEX)",
            example = "Hello",
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        String search,
    @Schema(
            description =
                "Search matching mode: SUBSTRING (case-sensitive), SUBSTRING_IC (case-insensitive), or REGEX",
            example = "SUBSTRING_IC")
        @Nullable SearchMode searchMode,
    @Schema(
            description =
                "Fields to search in. Use 'SOURCE_SEG' for source segment, or target language codes (e.g. 'es', 'fr')",
            example = "[\"SOURCE_SEG\"]")
        @Nullable
        @MaxCollectionSize(16)
        List<@SearchTargetToken String> searchTargets,
    @Schema(
            description =
                "Optional filter pattern to narrow the dataset before searching (regex checks applied if filterSearchMode=REGEX)")
        @Nullable String filterSearch,
    @Schema(
            description =
                "Filter matching mode: SUBSTRING (case-sensitive), SUBSTRING_IC (case-insensitive), or REGEX",
            example = "SUBSTRING_IC")
        @Nullable SearchMode filterSearchMode,
    @Schema(
            description =
                "Fields to filter on. Use 'SOURCE_SEG' for source segment, or target language codes (e.g. 'es', 'fr')",
            example = "[\"SOURCE_SEG\"]")
        @Nullable
        @MaxCollectionSize(16)
        List<@SearchTargetToken String> filterSearchTargets,
    @Schema(
            description =
                "Field to sort by (must match ListTranslationUnits sort for consistent indices)",
            example = "CREATED_AT")
        @Nullable TranslationUnitSortField sort,
    @Schema(
            description =
                "Sort direction (must match ListTranslationUnits dir for consistent indices)",
            example = "DESC")
        @Nullable SortDirection dir) {

  /** Constant for SOURCE_SEG target. */
  public static final String SEARCH_TARGET_SOURCE =
      TranslationUnitListCriteria.SEARCH_TARGET_SOURCE;

  /** Returns the effective search mode, defaulting to SUBSTRING_IC. */
  public SearchMode effectiveSearchMode() {
    return searchMode != null ? searchMode : SearchMode.SUBSTRING_IC;
  }

  /** Returns the effective filter mode, defaulting to SUBSTRING_IC. */
  public SearchMode effectiveFilterSearchMode() {
    return filterSearchMode != null ? filterSearchMode : SearchMode.SUBSTRING_IC;
  }

  /** Returns effective search targets, defaulting to SOURCE_SEG. */
  public List<String> effectiveSearchTargets() {
    return searchTargets != null && !searchTargets.isEmpty()
        ? normalizeTargets(searchTargets)
        : List.of(SEARCH_TARGET_SOURCE);
  }

  /** Returns effective filter targets, defaulting to SOURCE_SEG. */
  public List<String> effectiveFilterSearchTargets() {
    return filterSearchTargets != null && !filterSearchTargets.isEmpty()
        ? normalizeTargets(filterSearchTargets)
        : List.of(SEARCH_TARGET_SOURCE);
  }

  /** Returns true if filter is active. */
  public boolean hasFilter() {
    return filterSearch != null && !filterSearch.isBlank();
  }

  /** Returns the effective sort field, defaulting to CREATED_AT. */
  public TranslationUnitSortField effectiveSort() {
    return sort != null ? sort : TranslationUnitSortField.CREATED_AT;
  }

  /** Returns the effective direction, defaulting to DESC. */
  public SortDirection effectiveDir() {
    return dir != null ? dir : SortDirection.DESC;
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
