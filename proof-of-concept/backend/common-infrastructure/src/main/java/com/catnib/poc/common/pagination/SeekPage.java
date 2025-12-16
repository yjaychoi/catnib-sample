package com.catnib.poc.common.pagination;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Generic keyset-paginated response wrapper.
 *
 * <p>Provides a consistent response structure for all list APIs using cursor-based pagination. The
 * cursors are opaque strings that encode the position for forward/backward navigation.
 *
 * @param <T> the type of items in the page
 * @see PageInfo
 */
@Schema(description = "Paginated response using keyset/cursor pagination")
public record SeekPage<T>(
    @Schema(description = "Items in the current page") List<T> items,
    @Schema(description = "Pagination metadata") PageInfo page) {

  /**
   * Pagination metadata including cursors for navigation.
   *
   * @param limit the requested page size
   * @param total the total count of items matching the query (null if not requested)
   * @param nextCursor opaque cursor for the next page (null if no more items)
   * @param prevCursor opaque cursor for the previous page (null if at the start)
   */
  @Schema(description = "Pagination metadata")
  public record PageInfo(
      @Schema(description = "Requested page size", example = "50") int limit,
      @Schema(description = "Total count of items (null if not requested)", example = "12345")
          @Nullable Long total,
      @Schema(
              description = "Cursor for the next page (null if no more items)",
              example = "eyJzIjoibmFtZSIsImQiOiJhc2MiLCJ2IjpbIlByb2plY3QgWiIsIjEyMyJdfQ")
          @Nullable String nextCursor,
      @Schema(
              description = "Cursor for the previous page (null if at start)",
              example = "eyJzIjoibmFtZSIsImQiOiJhc2MiLCJ2IjpbIlByb2plY3QgQSIsIjEiXX0")
          @Nullable String prevCursor) {}

  /** Creates an empty page with no items. */
  public static <T> SeekPage<T> empty(int limit) {
    return new SeekPage<>(List.of(), new PageInfo(limit, 0L, null, null));
  }

  /** Creates a page from items with pagination info. */
  public static <T> SeekPage<T> of(
      List<T> items,
      int limit,
      @Nullable Long total,
      @Nullable String next,
      @Nullable String prev) {
    return new SeekPage<>(items, new PageInfo(limit, total, next, prev));
  }
}
