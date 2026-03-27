package com.catnib.poc.platform.pagination;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Offset-based paginated response.
 *
 * <p>Designed for virtualized table frameworks (TanStack, AG Grid, MUI X) that need position
 * awareness for scroll bar positioning and index-based navigation.
 *
 * @param <T> the type of items in the page
 */
@Schema(description = "Paginated response with offset and total count")
public record PageOf<T>(
    @Schema(description = "Starting index (0-based)", example = "0") int offset,
    @Schema(description = "Page size", example = "50") int limit,
    @Schema(description = "Total count of items", example = "12345") long total,
    @Schema(description = "Items in the current page") List<T> items) {

  /** Creates a page from items with pagination metadata. */
  public static <T> PageOf<T> from(int offset, int limit, long total, List<T> items) {
    return new PageOf<>(offset, limit, total, items);
  }

  /** Creates an empty page. */
  public static <T> PageOf<T> empty(int offset, int limit) {
    return new PageOf<>(offset, limit, 0L, List.of());
  }
}
