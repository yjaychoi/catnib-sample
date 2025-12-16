package com.catnib.poc.editor.usecase.project;

import com.catnib.poc.common.pagination.CursorCodec;
import com.catnib.poc.common.pagination.SeekPage;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.domain.project.ProjectSpecifications;
import com.catnib.poc.editor.dto.project.ListProjectsQuery;
import com.catnib.poc.editor.dto.project.ListProjectsQuery.ProjectSortField;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

/**
 * Use case for listing projects with keyset pagination.
 *
 * <p>Uses Spring Data's Scroll API for efficient cursor-based pagination.
 */
@Service
public class ListProjects {

  private final ProjectRepository repository;
  private final CursorCodec cursorCodec;

  public ListProjects(ProjectRepository repository, CursorCodec cursorCodec) {
    this.repository = repository;
    this.cursorCodec = cursorCodec;
  }

  /** Lists projects with keyset pagination. */
  public SeekPage<ProjectSummary> execute(ListProjectsQuery query) {
    // Build specification from search
    Specification<Project> spec = ProjectSpecifications.nameContains(query.search());

    // Build sort with id tiebreaker for stable ordering
    Sort sort = buildSort(query.effectiveSort(), query.effectiveDir());

    // Decode cursor or start from beginning
    ScrollPosition position = decodeCursor(query.cursor());

    // Execute query with scroll
    int limit = query.effectiveLimit();
    Window<Project> window =
        repository.findBy(spec, q -> q.sortBy(sort).limit(limit).scroll(position));

    // Map to DTOs
    List<ProjectSummary> items = window.getContent().stream().map(ProjectSummary::from).toList();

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

  private Sort buildSort(
      ProjectSortField sortField, com.catnib.poc.common.pagination.SortDirection dir) {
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
