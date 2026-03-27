package com.catnib.poc.tm.dto.tu;

import com.catnib.poc.platform.pagination.SortDirection;
import com.catnib.poc.platform.search.SearchMode;
import com.catnib.poc.platform.validation.MaxCollectionSize;
import com.catnib.poc.platform.validation.SearchTargetToken;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitListCriteria;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitSortField;
import com.catnib.poc.tm.language.LanguageTagCanonicalizer;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import org.jspecify.annotations.Nullable;

@Schema(description = "Query parameters for listing translation units")
public record ListTranslationUnitsQuery(
    @Schema(
            description = "Starting index (0-based)",
            example = "0",
            minimum = "0",
            defaultValue = "0")
        @PositiveOrZero(message = "Offset must be greater than or equal to 0")
        @Nullable Integer offset,
    @Schema(
            description = "Maximum items to return (1-200)",
            example = "50",
            minimum = "1",
            maximum = "200",
            defaultValue = "50")
        @Min(value = 1, message = "Limit must be greater than or equal to 1")
        @Max(value = 200, message = "Limit must be less than or equal to 200")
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

  public static final String SEARCH_TARGET_SOURCE =
      TranslationUnitListCriteria.SEARCH_TARGET_SOURCE;

  public static final int DEFAULT_OFFSET = 0;
  public static final int DEFAULT_LIMIT = 50;
  public static final int MAX_LIMIT = 200;

  public int effectiveOffset() {
    return offset != null ? offset : DEFAULT_OFFSET;
  }

  public int effectiveLimit() {
    return limit != null ? limit : DEFAULT_LIMIT;
  }

  public TranslationUnitSortField effectiveSort() {
    return sort != null ? sort : TranslationUnitSortField.CREATED_AT;
  }

  public SortDirection effectiveDir() {
    return dir != null ? dir : SortDirection.DESC;
  }

  public List<String> effectiveSearchTargets() {
    if (searchTargets != null && !searchTargets.isEmpty()) {
      return normalizeTargets(searchTargets);
    }
    if (search != null && !search.isBlank()) {
      return List.of(SEARCH_TARGET_SOURCE);
    }
    return List.of();
  }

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
