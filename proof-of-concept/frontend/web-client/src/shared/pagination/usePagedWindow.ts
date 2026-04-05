import { useCallback, useMemo } from "react";
import { useInfiniteQuery, type QueryKey } from "@tanstack/react-query";

export interface PageWindowResult<TItem> {
  items: Array<TItem | undefined>;
  loadedItems: TItem[];
  total: number;
  isFetchingNextPage: boolean;
  isLoading: boolean;
  hasItems: boolean;
  hasNextPage: boolean;
  loadMoreForIndex: (index: number) => void;
}

type PageOf<TItem> = {
  items?: TItem[];
  limit?: number;
  offset?: number;
  total?: number;
};

type UsePagedWindowOptions<TItem> = {
  enabled: boolean;
  initialPage?: PageOf<TItem>;
  pageSize: number;
  prefetchOffset?: number;
  queryKey: QueryKey;
  queryPage: (offset: number, limit: number, signal?: AbortSignal) => Promise<PageOf<TItem>>;
};

export function usePagedWindow<TItem>({
  enabled,
  initialPage,
  pageSize,
  prefetchOffset = 12,
  queryKey,
  queryPage,
}: UsePagedWindowOptions<TItem>): PageWindowResult<TItem> {
  const query = useInfiniteQuery({
    enabled,
    getNextPageParam: (lastPage) => {
      const lastOffset = lastPage.offset ?? 0;
      const lastItems = lastPage.items ?? [];
      const nextOffset = lastOffset + lastItems.length;
      const total = lastPage.total ?? 0;

      return nextOffset < total ? nextOffset : undefined;
    },
    initialData: initialPage
      ? {
          pageParams: [initialPage.offset ?? 0],
          pages: [initialPage],
        }
      : undefined,
    initialPageParam: initialPage?.offset ?? 0,
    queryFn: ({ pageParam = 0, signal }) => queryPage(pageParam, pageSize, signal),
    queryKey,
    staleTime: 30_000,
  });

  const pages = useMemo(() => query.data?.pages ?? [], [query.data?.pages]);
  const total = pages[0]?.total ?? initialPage?.total ?? 0;

  const items = useMemo(() => {
    if (total === 0) {
      return [] as Array<TItem | undefined>;
    }

    const indexed = Array.from({ length: total }) as Array<TItem | undefined>;
    for (const page of pages) {
      const offset = page.offset ?? 0;
      for (const [index, item] of (page.items ?? []).entries()) {
        indexed[offset + index] = item;
      }
    }
    return indexed;
  }, [pages, total]);

  const loadedItems = useMemo(() => pages.flatMap((page) => page.items ?? []), [pages]);

  const loadMoreForIndex = useCallback(
    (index: number) => {
      if (!query.hasNextPage || query.isFetchingNextPage) {
        return;
      }

      const loadedCount = loadedItems.length;
      if (loadedCount === 0 || index >= loadedCount - prefetchOffset) {
        void query.fetchNextPage();
      }
    },
    [loadedItems.length, prefetchOffset, query]
  );

  return {
    hasItems: total > 0,
    hasNextPage: query.hasNextPage ?? false,
    isFetchingNextPage: query.isFetchingNextPage,
    isLoading: query.isLoading,
    items,
    loadedItems,
    loadMoreForIndex,
    total,
  };
}
