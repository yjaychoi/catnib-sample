import type { ShellTab } from "../../../shell/state/shellTypes";
import { Icon } from "../../../shared/components/Icon";
import { VirtualizedList } from "../../../shared/components/VirtualizedList";
import type { PageWindowResult } from "../../../shared/pagination/usePagedWindow";
import type { StringsListRow } from "../model/stringsList";

export function StringsListView({
  activeTab,
  onSelectRow,
  rows,
  rowsWindow,
  selectedRowId,
}: {
  activeTab: ShellTab | null;
  onSelectRow: (row: { id: string; kind: "document" | "tm" }) => void;
  rows: StringsListRow[];
  rowsWindow: PageWindowResult<StringsListRow>;
  selectedRowId: string | null;
}) {
  if (activeTab == null) {
    return (
      <div className="pane-empty-state pane-empty-state--compact">
        <p>Open a document or TM tab to populate the shared Strings List.</p>
      </div>
    );
  }

  if (rows.length === 0) {
    return (
      <div className="pane-empty-state pane-empty-state--compact">
        <p>
          {activeTab.kind === "document"
            ? "No document rows in the current bootstrap page."
            : "No TM entries in the current query window."}
        </p>
      </div>
    );
  }

  return (
    <VirtualizedList
      className="strings-list-view"
      count={rowsWindow.total}
      estimateSize={68}
      getItemKey={(row, index) => row?.id ?? `strings-row-${index}`}
      items={rowsWindow.items}
      onRangeChange={rowsWindow.loadMoreForIndex}
      renderItem={({ item, index }) =>
        item ? (
          <button
            className={`strings-list-item ${item.id === selectedRowId ? "strings-list-item--active" : "strings-list-item--interactive"}`}
            onClick={() => onSelectRow({ id: item.id, kind: item.kind })}
            type="button"
          >
            <div className="strings-list-item__header">
              <span
                className={`strings-list-item__id ${item.id === selectedRowId ? "strings-list-item__id--active" : ""}`}
              >
                {item.idLabel}
              </span>
              {item.statusIcon ? (
                <Icon
                  className={`icon-xs strings-list-item__status strings-list-item__status--${item.statusTone}`}
                  name={item.statusIcon}
                />
              ) : null}
            </div>
            <div className="strings-list-item__title">
              {item.titleParts.map((part, partIndex) =>
                part.type === "tag" ? (
                  <span
                    className="strings-list-item__tag-token"
                    key={`tag:${item.id}:${partIndex}`}
                  >
                    {part.value}
                  </span>
                ) : (
                  <span key={`text:${item.id}:${partIndex}`}>{part.value}</span>
                )
              )}
            </div>
          </button>
        ) : (
          <div className="strings-list-item strings-list-item--placeholder" data-index={index} />
        )
      }
    />
  );
}
