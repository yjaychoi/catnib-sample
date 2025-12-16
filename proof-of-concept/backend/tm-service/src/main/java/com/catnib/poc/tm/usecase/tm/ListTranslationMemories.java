package com.catnib.poc.tm.usecase.tm;

import com.catnib.poc.common.pagination.CursorCodec;
import com.catnib.poc.common.pagination.SeekPage;
import com.catnib.poc.common.pagination.SortDirection;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tm.TranslationMemorySpecifications;
import com.catnib.poc.tm.dto.tm.ListTranslationMemoriesQuery;
import com.catnib.poc.tm.dto.tm.ListTranslationMemoriesQuery.TranslationMemorySortField;
import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

/**
 * Use case for listing translation memories with keyset pagination.
 *
 * <p>Uses Spring Data's Scroll API for efficient cursor-based pagination.
 */
@Service
public class ListTranslationMemories {

  private final TranslationMemoryRepository repository;
  private final CursorCodec cursorCodec;

  public ListTranslationMemories(TranslationMemoryRepository repository, CursorCodec cursorCodec) {
    this.repository = repository;
    this.cursorCodec = cursorCodec;
  }

  /** Lists translation memories with keyset pagination. */
  public SeekPage<TranslationMemorySummary> execute(ListTranslationMemoriesQuery query) {
    // Build specification from search
    Specification<TranslationMemory> spec =
        TranslationMemorySpecifications.nameContains(query.search());

    // Build sort with id tiebreaker for stable ordering
    Sort sort = buildSort(query.effectiveSort(), query.effectiveDir());

    // Decode cursor or start from beginning
    ScrollPosition position = decodeCursor(query.cursor());

    // Execute query with scroll
    int limit = query.effectiveLimit();
    Window<TranslationMemory> window =
        repository.findBy(spec, q -> q.sortBy(sort).limit(limit).scroll(position));

    // Map to DTOs
    List<TranslationMemorySummary> items =
        window.getContent().stream().map(TranslationMemorySummary::from).toList();

    // Get total if requested
    @Nullable Long total = query.effectiveIncludeTotal() ? repository.count(spec) : null;

    // Build cursors
    String nextCursor = null;
    String prevCursor = null;

    if (!window.isEmpty()) {
      if (window.hasNext()) {
        int lastIdx = window.getContent().size() - 1;
        ScrollPosition lastPos = window.positionAt(lastIdx);
        if (lastPos instanceof KeysetScrollPosition keysetPos) {
          nextCursor = cursorCodec.encode(keysetPos);
        }
      }
      ScrollPosition firstPos = window.positionAt(0);
      if (firstPos instanceof KeysetScrollPosition keysetPos) {
        prevCursor = cursorCodec.encodeReverse(keysetPos);
      }
    }

    return SeekPage.of(items, limit, total, nextCursor, prevCursor);
  }

  private Sort buildSort(TranslationMemorySortField sortField, SortDirection dir) {
    String field =
        switch (sortField) {
          case NAME -> "name";
          case CREATED_AT -> "createdAt";
        };

    Sort.Direction direction = dir.toSpringDirection();
    // Always add id as tiebreaker for stable ordering
    return Sort.by(direction, field).and(Sort.by(direction, "id"));
  }

  private ScrollPosition decodeCursor(@Nullable String cursor) {
    if (cursor == null || cursor.isBlank()) {
      return ScrollPosition.keyset();
    }
    KeysetScrollPosition decoded = cursorCodec.decode(cursor);
    return decoded != null ? decoded : ScrollPosition.keyset();
  }
}
