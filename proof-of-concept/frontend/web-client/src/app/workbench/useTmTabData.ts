import { useMemo } from "react";
import { tmService } from "../../api/generated";
import type { TmShellTab } from "../../shell/state/shellTypes";
import type {
  TranslationMemorySummary,
  TranslationUnitSummary,
} from "../../features/tm/model/tmTypes";
import { usePagedWindow } from "../../shared/pagination/usePagedWindow";

const TM_PAGE_SIZE = 100;

export function useTmTabData(activeTmTab: TmShellTab | null) {
  const summaryQuery = tmService.useGetTranslationMemory(activeTmTab?.tmId ?? "", {
    query: {
      enabled: activeTmTab != null,
      staleTime: 30_000,
    },
  });

  const unitsWindow = usePagedWindow<TranslationUnitSummary>({
    enabled: activeTmTab != null,
    pageSize: TM_PAGE_SIZE,
    queryKey: ["translation-units", activeTmTab?.tmId ?? null],
    queryPage: (offset, limit, signal) =>
      activeTmTab == null
        ? Promise.resolve({ items: [], limit, offset, total: 0 })
        : tmService
            .getTranslationUnits(
              activeTmTab.tmId,
              {
                dir: "DESC",
                limit,
                offset,
                sort: "CREATED_AT",
              },
              { signal }
            )
            .then(
              (response) => response.data as { items?: TranslationUnitSummary[]; total?: number }
            ),
  });

  const loadedUnits = useMemo(
    () => unitsWindow.loadedItems.filter(Boolean) as TranslationUnitSummary[],
    [unitsWindow.loadedItems]
  );

  return {
    activeTmSummary: (summaryQuery.data?.data ?? null) as TranslationMemorySummary | null,
    activeTmUnitsLoading: unitsWindow.isLoading,
    tmUnitsWindow: unitsWindow,
    loadedTmUnits: loadedUnits,
  };
}
