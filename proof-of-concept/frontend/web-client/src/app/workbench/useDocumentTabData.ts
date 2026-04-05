import { useMemo } from "react";
import {
  getDocumentSegments,
  useGetProjectDocumentEditor,
  type DocumentEditorBootstrap,
  type DocumentSegmentSummary,
} from "../../api/generated";
import type { DocumentShellTab } from "../../shell/state/shellTypes";
import { usePagedWindow } from "../../shared/pagination/usePagedWindow";

const DOCUMENT_PAGE_SIZE = 100;

export function useDocumentTabData(activeDocumentTab: DocumentShellTab | null) {
  const bootstrapQuery = useGetProjectDocumentEditor(
    activeDocumentTab?.projectId ?? "",
    activeDocumentTab?.documentId ?? "",
    {
      query: {
        enabled: activeDocumentTab != null,
        staleTime: 30_000,
      },
    }
  );

  const bootstrap = bootstrapQuery.data?.data ?? null;
  const segmentationId =
    bootstrap?.activeSegmentation?.segmentationId ??
    bootstrap?.document?.activeSegmentationId ??
    null;

  const segmentsWindow = usePagedWindow<DocumentSegmentSummary>({
    enabled: activeDocumentTab != null && segmentationId != null,
    initialPage: bootstrap?.segments,
    pageSize: DOCUMENT_PAGE_SIZE,
    queryKey: [
      "document-segments",
      activeDocumentTab?.projectId ?? null,
      activeDocumentTab?.documentId ?? null,
      segmentationId,
    ],
    queryPage: (offset, limit, signal) =>
      activeDocumentTab == null || segmentationId == null
        ? Promise.resolve({ items: [], limit, offset, total: 0 })
        : getDocumentSegments(
            activeDocumentTab.projectId,
            activeDocumentTab.documentId,
            segmentationId,
            {
              dir: "ASC",
              limit,
              offset,
              sort: "ORDINAL",
            },
            { signal }
          ).then((response) => response.data),
  });

  const loadedRows = useMemo(
    () => segmentsWindow.loadedItems.filter(Boolean) as DocumentSegmentSummary[],
    [segmentsWindow.loadedItems]
  );

  return {
    activeDocumentBootstrap: bootstrap as DocumentEditorBootstrap | null,
    activeDocumentError:
      bootstrapQuery.error instanceof Error ? bootstrapQuery.error.message : null,
    activeDocumentLoading: bootstrapQuery.isLoading,
    activeSegmentationId: segmentationId,
    documentRowsWindow: segmentsWindow,
    loadedDocumentRows: loadedRows,
  };
}
