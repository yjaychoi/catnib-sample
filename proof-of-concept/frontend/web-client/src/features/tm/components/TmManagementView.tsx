import { Icon } from "../../../shared/components/Icon";
import { VirtualizedList } from "../../../shared/components/VirtualizedList";
import type { PageWindowResult } from "../../../shared/pagination/usePagedWindow";
import type { TranslationMemorySummary } from "../model/tmTypes";

export function TmManagementView({
  currentTmId,
  onOpenTm,
  tms,
  tmsWindow,
}: {
  currentTmId: string | null;
  onOpenTm: (tm: TranslationMemorySummary) => void;
  tms: TranslationMemorySummary[];
  tmsWindow: PageWindowResult<TranslationMemorySummary>;
}) {
  if (tms.length === 0) {
    return (
      <div className="pane-empty-state pane-empty-state--compact">
        <p>No translation memories available.</p>
      </div>
    );
  }

  return (
    <VirtualizedList
      className="tm-management-scroll"
      count={tmsWindow.total}
      estimateSize={52}
      getItemKey={(tm, index) => tm?.id ?? `tm-${index}`}
      items={tmsWindow.items}
      onRangeChange={tmsWindow.loadMoreForIndex}
      renderItem={({ item, index }) =>
        item ? (
          <button
            className={
              item.id === currentTmId
                ? "tm-management-row-group tm-management-row-group--active"
                : "tm-management-row"
            }
            onClick={() => onOpenTm(item)}
            type="button"
          >
            <div
              className={
                item.id === currentTmId
                  ? "tm-management-row-group__title"
                  : "tm-management-row__title"
              }
            >
              <Icon
                className={`icon-sm tm-management-row__icon ${
                  item.id === currentTmId
                    ? "tm-management-row__icon--active"
                    : "tm-management-row__icon--inactive"
                }`}
                name="dataset"
              />
              <span>{item.name}</span>
            </div>
            <span
              className={
                item.id === currentTmId
                  ? "tm-management-row-group__meta"
                  : "tm-management-row__meta"
              }
            >
              {item.sourceLang ?? "--"}
              {" -> "}
              {item.targetLangs?.join(", ") ?? "--"}
            </span>
          </button>
        ) : (
          <div className="tm-management-row tm-management-row--placeholder" data-index={index} />
        )
      }
    />
  );
}
