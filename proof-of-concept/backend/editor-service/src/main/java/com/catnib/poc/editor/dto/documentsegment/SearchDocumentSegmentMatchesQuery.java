package com.catnib.poc.editor.dto.documentsegment;

import com.catnib.poc.editor.domain.document.query.DocumentSegmentSortField;
import com.catnib.poc.platform.pagination.SortDirection;
import com.catnib.poc.platform.search.SearchMode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import org.jspecify.annotations.Nullable;

@Schema(description = "Query parameters for finding matching document-segment indices")
public record SearchDocumentSegmentMatchesQuery(
    @Schema(
            description = "Search pattern (regex checks applied if searchMode=REGEX)",
            example = "budget",
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        String search,
    @Schema(description = "Search matching mode", example = "SUBSTRING_IC")
        @Nullable SearchMode searchMode,
    @Schema(description = "Optional filter pattern applied before match indexing")
        @Nullable String filter,
    @Schema(description = "Filter matching mode", example = "SUBSTRING_IC")
        @Nullable SearchMode filterMode,
    @Schema(
            description = "Field to sort by (must match list query for consistent indices)",
            example = "ORDINAL")
        @Nullable DocumentSegmentSortField sort,
    @Schema(
            description = "Sort direction (must match list query for consistent indices)",
            example = "ASC")
        @Nullable SortDirection dir) {

  public SearchMode effectiveSearchMode() {
    return searchMode != null ? searchMode : SearchMode.SUBSTRING_IC;
  }

  public SearchMode effectiveFilterMode() {
    return filterMode != null ? filterMode : SearchMode.SUBSTRING_IC;
  }

  public DocumentSegmentSortField effectiveSort() {
    return sort != null ? sort : DocumentSegmentSortField.ORDINAL;
  }

  public SortDirection effectiveDir() {
    return dir != null ? dir : SortDirection.ASC;
  }
}
