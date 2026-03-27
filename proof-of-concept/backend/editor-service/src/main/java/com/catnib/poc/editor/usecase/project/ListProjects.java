package com.catnib.poc.editor.usecase.project;

import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.domain.project.ProjectSpecifications;
import com.catnib.poc.editor.dto.project.ListProjectsQuery;
import com.catnib.poc.editor.dto.project.ListProjectsQuery.ProjectSortField;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import com.catnib.poc.editor.usecase.authz.CheckResourceAccess;
import com.catnib.poc.platform.pagination.PageOf;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Use case for listing projects with offset pagination.
 *
 * <p>Uses Spring Data's Pageable for efficient offset-based pagination with total count.
 */
@Service
@Transactional(readOnly = true)
public class ListProjects {

  private final ProjectRepository repository;
  private final CheckResourceAccess checkResourceAccess;

  public ListProjects(ProjectRepository repository, CheckResourceAccess checkResourceAccess) {
    this.repository = repository;
    this.checkResourceAccess = checkResourceAccess;
  }

  /** Lists projects with offset pagination. */
  public PageOf<ProjectSummary> execute(ListProjectsQuery query) {
    // Build specification from search
    Specification<Project> spec = ProjectSpecifications.nameContains(query.search());
    if (!checkResourceAccess.currentPrincipalHasGlobalBypass()) {
      spec = spec.and(ProjectSpecifications.readableBy(checkResourceAccess.currentUserIdOrThrow()));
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
    Page<Project> page = repository.findAll(spec, pageable);
    var items =
        page.getContent().stream().skip(remainder).limit(limit).map(ProjectSummary::from).toList();

    return PageOf.from(offset, limit, page.getTotalElements(), items);
  }

  private Sort buildSort(
      ProjectSortField sortField, com.catnib.poc.platform.pagination.SortDirection dir) {
    Sort.Direction direction = dir.toSpring();
    // Always add id as tiebreaker for stable ordering
    return Sort.by(direction, sortField.fieldName()).and(Sort.by(direction, "id"));
  }
}
