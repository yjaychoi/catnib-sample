package com.catnib.poc.platform.pagination;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Response containing indices of matching items in a result set.
 *
 * <p>Used for "jump to next match" functionality in virtualized tables. The client can use these
 * indices to navigate directly to matching rows.
 */
@Schema(description = "Match indices for jump-to-match functionality")
public record MatchedIndices(
    @Schema(description = "0-based indices of matching items", example = "[0, 15, 42, 99]")
        List<Long> indices,
    @Schema(description = "Total count of items in result set", example = "12345") long total) {

  /** Creates a MatchedIndices response. */
  public static MatchedIndices from(List<Long> indices, long total) {
    return new MatchedIndices(indices, total);
  }
}
