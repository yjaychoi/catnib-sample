package com.catnib.poc.tm.dto.tm;

import com.catnib.poc.platform.pagination.SortDirection;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import org.jspecify.annotations.Nullable;

@Schema(description = "Query parameters for listing translation memories")
public record ListTranslationMemoriesQuery(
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
    @Schema(description = "Field to sort by", example = "NAME")
        @Nullable TranslationMemorySortField sort,
    @Schema(description = "Sort direction", example = "ASC") @Nullable SortDirection dir,
    @Schema(
            description =
                "Literal case-insensitive substring search on the translation memory name")
        @Nullable String search) {

  public enum TranslationMemorySortField {
    NAME("name"),
    CREATED_AT("createdAt");

    private final String fieldName;

    TranslationMemorySortField(String fieldName) {
      this.fieldName = fieldName;
    }

    public String fieldName() {
      return fieldName;
    }
  }

  public static final int DEFAULT_OFFSET = 0;
  public static final int DEFAULT_LIMIT = 50;
  public static final int MAX_LIMIT = 200;

  public int effectiveOffset() {
    return offset != null ? offset : DEFAULT_OFFSET;
  }

  public int effectiveLimit() {
    return limit != null ? limit : DEFAULT_LIMIT;
  }

  public TranslationMemorySortField effectiveSort() {
    return sort != null ? sort : TranslationMemorySortField.CREATED_AT;
  }

  public SortDirection effectiveDir() {
    return dir != null ? dir : SortDirection.DESC;
  }
}
