package com.catnib.poc.platform.pagination;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * Pageable that starts at an exact row offset.
 *
 * <p>{@link PageRequest} can only start at a multiple of its page size, but the list APIs accept
 * any offset.
 */
public final class OffsetPageRequest extends PageRequest {

  private final long offset;

  private OffsetPageRequest(long offset, int limit, Sort sort) {
    super(Math.toIntExact(offset / limit), limit, sort);
    this.offset = offset;
  }

  public static Pageable startingAt(long offset, int limit, Sort sort) {
    return new OffsetPageRequest(offset, limit, sort);
  }

  @Override
  public long getOffset() {
    return offset;
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof OffsetPageRequest that && offset == that.offset && super.equals(other);
  }

  @Override
  public int hashCode() {
    return 31 * super.hashCode() + Long.hashCode(offset);
  }
}
