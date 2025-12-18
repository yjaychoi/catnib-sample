package com.catnib.poc.tm.usecase.tm;

import com.catnib.poc.common.pagination.PageOf;
import com.catnib.poc.common.pagination.SortDirection;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tm.TranslationMemorySpecifications;
import com.catnib.poc.tm.dto.tm.ListTranslationMemoriesQuery;
import com.catnib.poc.tm.dto.tm.ListTranslationMemoriesQuery.TranslationMemorySortField;
import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Use case for listing translation memories with offset pagination.
 *
 * <p>Uses Spring Data's Pageable for efficient offset-based pagination with total count.
 */
@Service
@Transactional(readOnly = true)
public class ListTranslationMemories {

  private final TranslationMemoryRepository repository;

  public ListTranslationMemories(TranslationMemoryRepository repository) {
    this.repository = repository;
  }

  /** Lists translation memories with offset pagination. */
  public PageOf<TranslationMemorySummary> execute(ListTranslationMemoriesQuery query) {
    // Build specification from search
    Specification<TranslationMemory> spec =
        TranslationMemorySpecifications.nameContains(query.search());

    // Build sort with id tiebreaker for stable ordering
    Sort sort = buildSort(query.effectiveSort(), query.effectiveDir());

    // Calculate page number from offset
    int offset = query.effectiveOffset();
    int limit = query.effectiveLimit();
    int pageNumber = offset / limit;

    Pageable pageable = PageRequest.of(pageNumber, limit, sort);

    // Execute query
    Page<TranslationMemory> page = repository.findAll(spec, pageable);

    // Map to DTOs
    return PageOf.from(
        offset,
        limit,
        page.getTotalElements(),
        page.getContent().stream().map(TranslationMemorySummary::from).toList());
  }

  private Sort buildSort(TranslationMemorySortField sortField, SortDirection dir) {
    Sort.Direction direction = dir.toSpring();
    // Always add id as tiebreaker for stable ordering
    return Sort.by(direction, sortField.fieldName()).and(Sort.by(direction, "id"));
  }
}
