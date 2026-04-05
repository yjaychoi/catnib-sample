import { useEffect, useLayoutEffect, useRef, useState } from "react";
import type { WorkbenchController } from "../../app/useWorkbenchController";
import { Icon } from "../../shared/components/Icon";
import { fileVisualForName, tmFileVisual } from "../../shared/fileVisual";

const TAB_VISIBILITY_MARGIN = 32;

export function WorkbenchEditorTabs({ controller }: { controller: WorkbenchController }) {
  const { shell, actions } = controller;
  const tabStripRef = useRef<HTMLDivElement | null>(null);
  const activeTabRef = useRef<HTMLDivElement | null>(null);
  const [indicators, setIndicators] = useState({
    canScrollLeft: false,
    canScrollRight: false,
  });

  useEffect(() => {
    const element = tabStripRef.current;
    if (!element) {
      return;
    }

    const updateIndicators = () => {
      const maxScrollLeft = element.scrollWidth - element.clientWidth;
      setIndicators({
        canScrollLeft: element.scrollLeft > 2,
        canScrollRight: maxScrollLeft - element.scrollLeft > 2,
      });
    };

    updateIndicators();
    element.addEventListener("scroll", updateIndicators, { passive: true });
    const resizeObserver =
      typeof ResizeObserver === "undefined" ? null : new ResizeObserver(() => updateIndicators());
    resizeObserver?.observe(element);
    window.addEventListener("resize", updateIndicators);

    return () => {
      element.removeEventListener("scroll", updateIndicators);
      resizeObserver?.disconnect();
      window.removeEventListener("resize", updateIndicators);
    };
  }, [shell.activeTabId, shell.openTabs]);

  useLayoutEffect(() => {
    const tabStrip = tabStripRef.current;
    const activeTab = activeTabRef.current;
    if (!tabStrip || !activeTab) {
      return;
    }

    const visibleStart = tabStrip.scrollLeft + TAB_VISIBILITY_MARGIN;
    const visibleEnd = tabStrip.scrollLeft + tabStrip.clientWidth - TAB_VISIBILITY_MARGIN;
    const tabStart = activeTab.offsetLeft;
    const tabEnd = tabStart + activeTab.offsetWidth;

    if (tabStart < visibleStart) {
      scrollTabStripTo(tabStrip, Math.max(0, tabStart - TAB_VISIBILITY_MARGIN));
      return;
    }

    if (tabEnd > visibleEnd) {
      scrollTabStripTo(
        tabStrip,
        Math.max(0, tabEnd - tabStrip.clientWidth + TAB_VISIBILITY_MARGIN)
      );
    }
  }, [shell.activeTabId, shell.openTabs]);

  return (
    <div
      className={`editor-tabs-shell ${
        indicators.canScrollLeft ? "editor-tabs-shell--can-scroll-left" : ""
      } ${indicators.canScrollRight ? "editor-tabs-shell--can-scroll-right" : ""}`}
    >
      <div
        aria-label="Open workbench tabs"
        className="editor-tabs"
        ref={tabStripRef}
        role="tablist"
      >
        {shell.openTabs.length === 0 ? (
          <div className="editor-tabs__empty">No open tabs</div>
        ) : (
          shell.openTabs.flatMap((tab, index) => {
            const visual = tab.kind === "document" ? fileVisualForName(tab.title) : tmFileVisual();
            const isActive = tab.id === shell.activeTabId;
            return [
              <div
                aria-selected={isActive}
                className={`editor-tab ${isActive ? "editor-tab--active active" : ""}`}
                key={tab.id}
                ref={isActive ? activeTabRef : null}
                onClick={() => actions.setActiveTabId(tab.id)}
                onKeyDown={(event) => {
                  if (event.key === "Enter" || event.key === " ") {
                    event.preventDefault();
                    actions.setActiveTabId(tab.id);
                  }
                }}
                role="tab"
                tabIndex={0}
              >
                <Icon
                  className={`icon-md editor-tab__icon ${visual.toneClass}`}
                  name={visual.icon}
                />
                <span className="editor-tab__label">{leafName(tab.title)}</span>
                <button
                  aria-label={`Close ${leafName(tab.title)}`}
                  className="editor-tab__close"
                  onClick={(event) => {
                    event.stopPropagation();
                    actions.closeTab(tab.id);
                  }}
                  type="button"
                >
                  <Icon className="icon-sm" name="close" />
                </button>
              </div>,
              index < shell.openTabs.length - 1 ? (
                <div className="tab-divider" key={`${tab.id}:divider`} />
              ) : null,
            ];
          })
        )}
      </div>
    </div>
  );
}

function leafName(value: string): string {
  const parts = value.split("/").filter(Boolean);
  return parts[parts.length - 1] ?? value;
}

function scrollTabStripTo(tabStrip: HTMLDivElement, left: number) {
  if (typeof tabStrip.scrollTo === "function") {
    tabStrip.scrollTo({ left, behavior: "auto" });
    return;
  }

  tabStrip.scrollLeft = left;
}
