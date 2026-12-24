import { useMemo } from "react";
import {
  getDocumentSegments,
  type DocumentSegmentSummary,
  type TranslationStepRowSummary,
} from "../../api/generated";
import { tmService } from "../../api/generated";
import {
  buildDocumentStringsListRows,
  buildTmStringsListRows,
  type StringsListRow,
} from "../../features/strings-list/model/stringsList";
import type { TranslationUnitSummary } from "../../features/tm/model/tmTypes";
import type { ShellTab } from "../../shell/state/shellTypes";
import { usePagedWindow, type PageWindowResult } from "../../shared/pagination/usePagedWindow";

const STRINGS_PAGE_SIZE = 100;

type UseStringsListDataOptions = {
  activeSegmentationId: string | null;
  activeTab: ShellTab | null;
  selectedActivity: string;
  stepRowsBySegmentId?: ReadonlyMap<string, TranslationStepRowSummary>;
  stringsFilter: string;
};

export function useStringsListData({
  activeSegmentationId,
  activeTab,
  selectedActivity,
  stepRowsBySegmentId,
  stringsFilter,
}: UseStringsListDataOptions) {
  const filter = normaliseFilter(stringsFilter);
  const stringsModeActive = selectedActivity === "strings";

  const documentRowsWindow = usePagedWindow<DocumentSegmentSummary>({
    enabled: stringsModeActive && activeTab?.kind === "document" && activeSegmentationId != null,
    pageSize: STRINGS_PAGE_SIZE,
    queryKey: [
      "strings-document-rows",
      activeTab?.kind === "document" ? activeTab.projectId : null,
      activeTab?.kind === "document" ? activeTab.documentId : null,
      activeSegmentationId,
      filter,
    ],
    queryPage: (offset, limit, signal) =>
      activeTab == null || activeTab.kind !== "document" || activeSegmentationId == null
        ? Promise.resolve({ items: [], limit, offset, total: 0 })
        : getDocumentSegments(
            activeTab.projectId,
            activeTab.documentId,
            activeSegmentationId,
            {
              dir: "ASC",
              filter: filter || undefined,
              filterMode: "SUBSTRING_IC",
              limit,
              offset,
              sort: "ORDINAL",
            },
            { signal }
          ).then((response) => response.data),
  });

  const tmRowsWindow = usePagedWindow<TranslationUnitSummary>({
    enabled: stringsModeActive && activeTab?.kind === "tm",
    pageSize: STRINGS_PAGE_SIZE,
    queryKey: ["strings-tm-rows", activeTab?.kind === "tm" ? activeTab.tmId : null, filter],
    queryPage: (offset, limit, signal) =>
      activeTab == null || activeTab.kind !== "tm"
        ? Promise.resolve({ items: [], limit, offset, total: 0 })
        : tmService
            .getTranslationUnits(
              activeTab.tmId,
              {
                dir: "DESC",
                limit,
                offset,
                search: filter || undefined,
                searchMode: "SUBSTRING_IC",
                searchTargets: filter ? ["SOURCE_SEG"] : undefined,
                sort: "CREATED_AT",
              },
              { signal }
            )
            .then(
              (response) => response.data as { items?: TranslationUnitSummary[]; total?: number }
            ),
  });

  const rows = useMemo(() => {
    if (!stringsModeActive || activeTab == null) {
      return [];
    }

    if (activeTab.kind === "document") {
      return buildDocumentStringsListRows(
        documentRowsWindow.loadedItems.filter(Boolean) as DocumentSegmentSummary[],
        stepRowsBySegmentId
      );
    }

    return buildTmStringsListRows(
      tmRowsWindow.loadedItems.filter(Boolean) as TranslationUnitSummary[]
    );
  }, [
    activeTab,
    documentRowsWindow.loadedItems,
    stepRowsBySegmentId,
    stringsModeActive,
    tmRowsWindow.loadedItems,
  ]);

  const stringsRowsWindow = useMemo<PageWindowResult<StringsListRow>>(() => {
    const sourceWindow = activeTab?.kind === "document" ? documentRowsWindow : tmRowsWindow;
    return {
      ...sourceWindow,
      items:
        activeTab?.kind === "document"
          ? sourceWindow.items.map((item) =>
              item
                ? buildDocumentStringsListRows(
                    [item as DocumentSegmentSummary],
                    stepRowsBySegmentId
                  )[0]
                : undefined
            )
          : sourceWindow.items.map((item) =>
              item ? buildTmStringsListRows([item as TranslationUnitSummary])[0] : undefined
            ),
      loadedItems: rows,
    };
  }, [activeTab?.kind, documentRowsWindow, rows, stepRowsBySegmentId, tmRowsWindow]);

  return {
    stringsRows: rows as StringsListRow[],
    stringsRowsWindow,
  };
}

function normaliseFilter(value: string): string {
  return value.trim();
}
