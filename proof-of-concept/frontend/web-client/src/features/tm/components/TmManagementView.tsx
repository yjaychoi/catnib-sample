import { Icon } from "../../../shared/components/Icon";
import { ScrollContainer } from "../../../shared/components/ScrollContainer";
import type { TranslationMemorySummary } from "../model/tmTypes";

export function TmManagementView({
  currentTmId,
  onOpenTm,
  tms,
}: {
  currentTmId: string | null;
  onOpenTm: (tm: TranslationMemorySummary) => void;
  tms: TranslationMemorySummary[];
}) {
  if (tms.length === 0) {
    return (
      <div className="pane-empty-state pane-empty-state--compact">
        <p>No translation memories available.</p>
      </div>
    );
  }

  return (
    <ScrollContainer axis="y" className="tm-management-scroll">
      <div className="resource-list">
        {tms.map((tm) => (
          <button
            className={
              tm.id === currentTmId
                ? "tm-management-row-group tm-management-row-group--active"
                : "tm-management-row"
            }
            key={tm.id}
            onClick={() => onOpenTm(tm)}
            type="button"
          >
            <div
              className={
                tm.id === currentTmId
                  ? "tm-management-row-group__title"
                  : "tm-management-row__title"
              }
            >
              <Icon
                className={`icon-sm tm-management-row__icon ${
                  tm.id === currentTmId
                    ? "tm-management-row__icon--active"
                    : "tm-management-row__icon--inactive"
                }`}
                name="dataset"
              />
              <span>{tm.name}</span>
            </div>
            <span
              className={
                tm.id === currentTmId ? "tm-management-row-group__meta" : "tm-management-row__meta"
              }
            >
              {tm.sourceLang ?? "--"}
              {" -> "}
              {tm.targetLangs?.join(", ") ?? "--"}
            </span>
          </button>
        ))}
      </div>
    </ScrollContainer>
  );
}
