package com.catnib.poc.tm.usecase.tm;

import com.catnib.poc.platform.pagination.PageOf;
import com.catnib.poc.platform.pagination.SortDirection;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tm.TranslationMemorySpecifications;
import com.catnib.poc.tm.dto.tm.ListTranslationMemoriesQuery;
import com.catnib.poc.tm.dto.tm.ListTranslationMemoriesQuery.TranslationMemorySortField;
import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import com.catnib.poc.tm.usecase.authz.CheckResourceAccess;
import java.util.Set;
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
  private final CheckResourceAccess checkResourceAccess;

  public ListTranslationMemories(
      TranslationMemoryRepository repository, CheckResourceAccess checkResourceAccess) {
    this.repository = repository;
    this.checkResourceAccess = checkResourceAccess;
  }

  /** Lists translation memories with offset pagination. */
  public PageOf<TranslationMemorySummary> execute(ListTranslationMemoriesQuery query) {
    // Build specification from search
    Specification<TranslationMemory> spec =
        TranslationMemorySpecifications.nameContains(query.search());
    if (!checkResourceAccess.currentPrincipalHasGlobalBypass()) {
      spec =
          spec.and(
              TranslationMemorySpecifications.readableBy(
                  checkResourceAccess.currentUserIdOrThrow()));
    }

    // Build sort with id tiebreaker for stable ordering
    Sort sort = buildSort(query.effectiveSort(), query.effectiveDir());

    // Derive an over-fetch window that can be sliced to the exact requested offset.
    int offset = query.effectiveOffset();
    int limit = query.effectiveLimit();
    int pageNumber = offset / limit;
    int remainder = offset % limit;

    Pageable pageable = PageRequest.of(pageNumber, limit + remainder, sort);

    // Execute query
    Page<TranslationMemory> page = repository.findAll(spec, pageable);
    var pageIds = page.getContent().stream().map(TranslationMemory::getId).toList();
    var targetLangsByTmId =
        pageIds.isEmpty()
            ? java.util.Map.<java.util.UUID, Set<String>>of()
            : repository.findTargetLangsByTmIds(pageIds);
    var items =
        page.getContent().stream()
            .skip(remainder)
            .limit(limit)
            .map(
                tm ->
                    TranslationMemorySummary.from(
                        tm, targetLangsByTmId.getOrDefault(tm.getId(), Set.of())))
            .toList();

    return PageOf.from(offset, limit, page.getTotalElements(), items);
  }

  private Sort buildSort(TranslationMemorySortField sortField, SortDirection dir) {
    Sort.Direction direction = dir.toSpring();
    // Always add id as tiebreaker for stable ordering
    return Sort.by(direction, sortField.fieldName()).and(Sort.by(direction, "id"));
  }
}
