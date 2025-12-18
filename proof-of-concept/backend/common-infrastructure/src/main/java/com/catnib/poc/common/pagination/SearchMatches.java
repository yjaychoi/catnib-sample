package com.catnib.poc.common.pagination;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Response containing indices of all search matches.
 *
 * <p>Used for "jump to next match" functionality in virtualized tables. The client can use these
 * indices to navigate directly to matching rows.
 */
@Schema(description = "Search match indices for jump-to-match functionality")
public record SearchMatches(
    @Schema(description = "0-based indices of matching items", example = "[0, 15, 42, 99]")
        List<Long> indices,
    @Schema(description = "Total count of items in result set", example = "12345") long total) {

  /** Creates a SearchMatches response. */
  public static SearchMatches from(List<Long> indices, long total) {
    return new SearchMatches(indices, total);
  }
}
