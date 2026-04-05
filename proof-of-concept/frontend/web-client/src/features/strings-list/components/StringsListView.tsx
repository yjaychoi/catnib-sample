import type { ShellTab } from "../../../shell/state/shellTypes";
import { Icon } from "../../../shared/components/Icon";
import { ScrollContainer } from "../../../shared/components/ScrollContainer";
import type { StringsListRow } from "../model/stringsList";

export function StringsListView({
  activeTab,
  onSelectRow,
  rows,
  selectedRowId,
}: {
  activeTab: ShellTab | null;
  onSelectRow: (row: { id: string; kind: "document" | "tm" }) => void;
  rows: StringsListRow[];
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
    <ScrollContainer axis="y" className="strings-list-view">
      {rows.map((row) => (
        <button
          className={`strings-list-item ${row.id === selectedRowId ? "strings-list-item--active" : "strings-list-item--interactive"}`}
          key={row.id}
          onClick={() => onSelectRow({ id: row.id, kind: row.kind })}
          type="button"
        >
          <div className="strings-list-item__header">
            <span
              className={`strings-list-item__id ${row.id === selectedRowId ? "strings-list-item__id--active" : ""}`}
            >
              {row.idLabel}
            </span>
            {row.statusIcon ? (
              <Icon
                className={`icon-xs strings-list-item__status strings-list-item__status--${row.statusTone}`}
                name={row.statusIcon}
              />
            ) : null}
          </div>
          <div className="strings-list-item__title">
            {row.titleParts.map((part, index) =>
              part.type === "tag" ? (
                <span className="strings-list-item__tag-token" key={`tag:${row.id}:${index}`}>
                  {part.value}
                </span>
              ) : (
                <span key={`text:${row.id}:${index}`}>{part.value}</span>
              )
            )}
          </div>
        </button>
      ))}
    </ScrollContainer>
  );
}
