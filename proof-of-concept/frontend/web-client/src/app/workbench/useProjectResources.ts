import { useEffect, useMemo } from "react";
import { useQuery } from "@tanstack/react-query";
import {
  getProject,
  getProjectDocuments,
  getProjects,
  type DocumentSummary,
  type ProjectSummary,
} from "../../api/generated";
import { tmService } from "../../api/generated";
import { usePagedWindow } from "../../shared/pagination/usePagedWindow";
import type { TranslationMemorySummary } from "../../features/tm/model/tmTypes";

const LIST_PAGE_SIZE = 50;

export function useProjectResources(selectedProjectId: string | null, explorerFilter: string) {
  const projectSearch = normaliseFilter(explorerFilter);
  const projectsWindow = usePagedWindow<ProjectSummary>({
    enabled: true,
    pageSize: LIST_PAGE_SIZE,
    queryKey: ["projects", projectSearch],
    queryPage: (offset, limit, signal) =>
      getProjects(
        {
          dir: "ASC",
          limit,
          offset,
          search: projectSearch || undefined,
          sort: "NAME",
        },
        { signal }
      ).then((response) => response.data),
  });

  const currentProjectQuery = useQuery({
    enabled: selectedProjectId != null,
    queryFn: ({ signal }) =>
      selectedProjectId == null
        ? Promise.resolve(null)
        : getProject(selectedProjectId, { signal }).then((response) => response.data),
    queryKey: ["project", selectedProjectId],
    staleTime: 30_000,
  });

  const projectDocumentsWindow = usePagedWindow<DocumentSummary>({
    enabled: selectedProjectId != null,
    pageSize: LIST_PAGE_SIZE,
    queryKey: ["project-documents", selectedProjectId, projectSearch],
    queryPage: (offset, limit, signal) =>
      selectedProjectId == null
        ? Promise.resolve({ items: [], limit, offset, total: 0 })
        : getProjectDocuments(
            selectedProjectId,
            {
              dir: "ASC",
              limit,
              offset,
              search: projectSearch || undefined,
              sort: "NAME",
            },
            { signal }
          ).then((response) => response.data),
  });

  const tmWindow = usePagedWindow<TranslationMemorySummary>({
    enabled: true,
    pageSize: LIST_PAGE_SIZE,
    queryKey: ["translation-memories", projectSearch],
    queryPage: (offset, limit, signal) =>
      tmService
        .getTranslationMemories(
          {
            dir: "ASC",
            limit,
            offset,
            search: projectSearch || undefined,
            sort: "NAME",
          },
          { signal }
        )
        .then(
          (response) => response.data as { items?: TranslationMemorySummary[]; total?: number }
        ),
  });

  const projects = useMemo(
    () => projectsWindow.loadedItems.filter(Boolean) as ProjectSummary[],
    [projectsWindow.loadedItems]
  );
  const projectDocuments = useMemo(
    () => projectDocumentsWindow.loadedItems.filter(Boolean) as DocumentSummary[],
    [projectDocumentsWindow.loadedItems]
  );
  const translationMemories = useMemo(
    () => tmWindow.loadedItems.filter(Boolean) as TranslationMemorySummary[],
    [tmWindow.loadedItems]
  );

  const currentProject =
    currentProjectQuery.data ??
    (selectedProjectId == null
      ? (projects[0] ?? null)
      : (projects.find((project) => project.id === selectedProjectId) ?? null));

  const {
    hasNextPage: hasMoreProjects,
    isFetchingNextPage: isFetchingProjects,
    loadMoreForIndex: loadMoreProjects,
    loadedItems: loadedProjectItems,
  } = projectsWindow;
  const {
    hasNextPage: hasMoreProjectDocuments,
    isFetchingNextPage: isFetchingProjectDocuments,
    loadMoreForIndex: loadMoreProjectDocuments,
    loadedItems: loadedProjectDocumentItems,
  } = projectDocumentsWindow;

  useEffect(() => {
    if (hasMoreProjects && !isFetchingProjects) {
      loadMoreProjects(loadedProjectItems.length);
    }
  }, [hasMoreProjects, isFetchingProjects, loadMoreProjects, loadedProjectItems.length]);

  useEffect(() => {
    if (hasMoreProjectDocuments && !isFetchingProjectDocuments) {
      loadMoreProjectDocuments(loadedProjectDocumentItems.length);
    }
  }, [
    hasMoreProjectDocuments,
    isFetchingProjectDocuments,
    loadMoreProjectDocuments,
    loadedProjectDocumentItems.length,
  ]);

  return {
    currentProject,
    projectDocuments,
    projectDocumentsWindow,
    projects,
    projectsWindow,
    translationMemories,
    tmWindow,
  };
}

function normaliseFilter(value: string): string {
  return value.trim();
}
