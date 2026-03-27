package com.catnib.poc.tm.dto.tu;

import com.catnib.poc.platform.pagination.SortDirection;
import com.catnib.poc.platform.search.SearchMode;
import com.catnib.poc.platform.validation.MaxCollectionSize;
import com.catnib.poc.platform.validation.SearchTargetToken;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitListCriteria;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitSortField;
import com.catnib.poc.tm.language.LanguageTagCanonicalizer;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import org.jspecify.annotations.Nullable;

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

  public static final String SEARCH_TARGET_SOURCE =
      TranslationUnitListCriteria.SEARCH_TARGET_SOURCE;

  public SearchMode effectiveSearchMode() {
    return searchMode != null ? searchMode : SearchMode.SUBSTRING_IC;
  }

  public SearchMode effectiveFilterSearchMode() {
    return filterSearchMode != null ? filterSearchMode : SearchMode.SUBSTRING_IC;
  }

  public List<String> effectiveSearchTargets() {
    return searchTargets != null && !searchTargets.isEmpty()
        ? normalizeTargets(searchTargets)
        : List.of(SEARCH_TARGET_SOURCE);
  }

  public List<String> effectiveFilterSearchTargets() {
    return filterSearchTargets != null && !filterSearchTargets.isEmpty()
        ? normalizeTargets(filterSearchTargets)
        : List.of(SEARCH_TARGET_SOURCE);
  }

  public boolean hasFilter() {
    return filterSearch != null && !filterSearch.isBlank();
  }

  public TranslationUnitSortField effectiveSort() {
    return sort != null ? sort : TranslationUnitSortField.CREATED_AT;
  }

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
