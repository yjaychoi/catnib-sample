package com.catnib.poc.editor.dto.project;

import com.catnib.poc.common.pagination.SortDirection;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/**
 * Query parameters for listing projects with offset pagination.
 *
 * @param sort the field to sort by (null defaults to CREATED_AT)
 * @param dir sort direction (null defaults to DESC)
 * @param offset starting index (0-based, defaults to 0)
 * @param limit maximum items to return (clamped to 1-200)
 * @param search optional regex/substring search on name
 */
@Schema(description = "Query parameters for listing projects")
public record ListProjectsQuery(
    @Schema(description = "Starting index (0-based)", example = "0") @Nullable Integer offset,
    @Schema(description = "Maximum items to return (1-200)", example = "50")
        @Nullable Integer limit,
    @Schema(description = "Field to sort by", example = "NAME") @Nullable ProjectSortField sort,
    @Schema(description = "Sort direction", example = "ASC") @Nullable SortDirection dir,
    @Schema(description = "Literal case-insensitive substring search on the project name")
        @Nullable String search) {

  /** Fields available for sorting. */
  public enum ProjectSortField {
    NAME("name"),
    CREATED_AT("createdAt");

    private final String fieldName;

    ProjectSortField(String fieldName) {
      this.fieldName = fieldName;
    }

    public String fieldName() {
      return fieldName;
    }
  }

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
  public ProjectSortField effectiveSort() {
    return sort != null ? sort : ProjectSortField.CREATED_AT;
  }

  /** Returns the effective direction, defaulting to DESC. */
  public SortDirection effectiveDir() {
    return dir != null ? dir : SortDirection.DESC;
  }
}
