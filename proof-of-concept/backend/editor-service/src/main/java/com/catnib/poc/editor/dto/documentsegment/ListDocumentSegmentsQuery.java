package com.catnib.poc.editor.dto.documentsegment;

import com.catnib.poc.editor.domain.document.query.DocumentSegmentSortField;
import com.catnib.poc.platform.pagination.SortDirection;
import com.catnib.poc.platform.search.SearchMode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import org.jspecify.annotations.Nullable;

@Schema(description = "Query parameters for listing document segments")
public record ListDocumentSegmentsQuery(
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
    @Schema(description = "Field to sort by", example = "ORDINAL")
        @Nullable DocumentSegmentSortField sort,
    @Schema(description = "Sort direction", example = "ASC") @Nullable SortDirection dir,
    @Schema(description = "Optional filter pattern applied to the segment source text")
        @Nullable String filter,
    @Schema(description = "Filter matching mode", example = "SUBSTRING_IC")
        @Nullable SearchMode filterMode) {

  public static final int DEFAULT_OFFSET = 0;
  public static final int DEFAULT_LIMIT = 50;

  public int effectiveOffset() {
    return offset != null ? offset : DEFAULT_OFFSET;
  }

  public int effectiveLimit() {
    return limit != null ? limit : DEFAULT_LIMIT;
  }

  public DocumentSegmentSortField effectiveSort() {
    return sort != null ? sort : DocumentSegmentSortField.ORDINAL;
  }

  public SortDirection effectiveDir() {
    return dir != null ? dir : SortDirection.ASC;
  }

  public SearchMode effectiveFilterMode() {
    return filterMode != null ? filterMode : SearchMode.SUBSTRING_IC;
  }
}
