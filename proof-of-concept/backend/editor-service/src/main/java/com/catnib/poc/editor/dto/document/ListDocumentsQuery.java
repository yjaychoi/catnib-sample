package com.catnib.poc.editor.dto.document;

import com.catnib.poc.platform.pagination.SortDirection;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import org.jspecify.annotations.Nullable;

@Schema(description = "Query parameters for listing project documents")
public record ListDocumentsQuery(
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
    @Schema(description = "Field to sort by", example = "CREATED_AT")
        @Nullable DocumentSortField sort,
    @Schema(description = "Sort direction", example = "DESC") @Nullable SortDirection dir,
    @Schema(description = "Literal case-insensitive substring search on the document name")
        @Nullable String search) {

  public enum DocumentSortField {
    NAME("name"),
    CREATED_AT("createdAt");

    private final String fieldName;

    DocumentSortField(String fieldName) {
      this.fieldName = fieldName;
    }

    public String fieldName() {
      return fieldName;
    }
  }

  public static final int DEFAULT_OFFSET = 0;
  public static final int DEFAULT_LIMIT = 50;

  public int effectiveOffset() {
    return offset != null ? offset : DEFAULT_OFFSET;
  }

  public int effectiveLimit() {
    return limit != null ? limit : DEFAULT_LIMIT;
  }

  public DocumentSortField effectiveSort() {
    return sort != null ? sort : DocumentSortField.CREATED_AT;
  }

  public SortDirection effectiveDir() {
    return dir != null ? dir : SortDirection.DESC;
  }
}
