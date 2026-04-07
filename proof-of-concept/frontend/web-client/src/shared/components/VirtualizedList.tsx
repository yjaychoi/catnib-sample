import { useEffect, useMemo, useRef, useState } from "react";
import { useVirtualizer } from "@tanstack/react-virtual";
import { ScrollContainer, type ScrollContainerHandle } from "./ScrollContainer";
import type { ReactNode } from "react";

type VirtualizedListProps<TItem> = {
  className?: string;
  count: number;
  estimateSize: number;
  getItemKey?: (item: TItem | undefined, index: number) => string | number;
  items: Array<TItem | undefined>;
  onRangeChange?: (lastIndex: number) => void;
  overscan?: number;
  renderItem: (args: {
    index: number;
    item: TItem | undefined;
    measureElement: (element: HTMLElement | null) => void;
  }) => ReactNode;
};

export function VirtualizedList<TItem>({
  className,
  count,
  estimateSize,
  getItemKey,
  items,
  onRangeChange,
  overscan = 8,
  renderItem,
}: VirtualizedListProps<TItem>) {
  const scrollRef = useRef<ScrollContainerHandle | null>(null);
  const [scrollElement, setScrollElement] = useState<HTMLElement | null>(null);

  useEffect(() => {
    const frame = requestAnimationFrame(() => {
      setScrollElement(
        scrollRef.current?.getScrollElement() ?? scrollRef.current?.getElement() ?? null
      );
    });
    return () => cancelAnimationFrame(frame);
  });

  // eslint-disable-next-line react-hooks/incompatible-library
  const virtualizer = useVirtualizer({
    count,
    estimateSize: () => estimateSize,
    getScrollElement: () => scrollElement,
    getItemKey: (index) => getItemKey?.(items[index], index) ?? index,
    initialRect: {
      height: 640,
      width: 0,
    },
    measureElement: (element) =>
      Math.round(element?.getBoundingClientRect().height ?? estimateSize),
    overscan,
  });

  const virtualItems = virtualizer.getVirtualItems();

  useEffect(() => {
    const lastItem = virtualItems[virtualItems.length - 1];
    if (lastItem) {
      onRangeChange?.(lastItem.index);
    }
  }, [onRangeChange, virtualItems]);

  const totalSize = useMemo(() => Math.ceil(virtualizer.getTotalSize()), [virtualizer]);

  return (
    <ScrollContainer axis="y" className={className} ref={scrollRef}>
      <div className="virtualized-list" style={{ height: totalSize, position: "relative" }}>
        {virtualItems.map((virtualItem) => (
          <div
            className="virtualized-list__item"
            data-index={virtualItem.index}
            key={virtualItem.key}
            ref={virtualizer.measureElement}
            style={{
              left: 0,
              position: "absolute",
              top: 0,
              transform: `translateY(${Math.round(virtualItem.start)}px)`,
              width: "100%",
            }}
          >
            {renderItem({
              index: virtualItem.index,
              item: items[virtualItem.index],
              measureElement: virtualizer.measureElement,
            })}
          </div>
        ))}
      </div>
    </ScrollContainer>
  );
}
