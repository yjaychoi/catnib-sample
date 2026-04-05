import type { WorkbenchController } from "../../app/useWorkbenchController";
import { Icon } from "../../shared/components/Icon";
import { ScrollContainer } from "../../shared/components/ScrollContainer";

export function WorkbenchBottomPanel({ controller }: { controller: WorkbenchController }) {
  const { activeTab, bottomViewId, bottomViews, shell, actions } = controller;

  if (!shell.bottom.visible) {
    return null;
  }

  return (
    <section className="bottom-panel" style={{ height: shell.bottom.size }}>
      <div className="bottom-panel__header panel-header">
        <div className="panel-tabs">
          {bottomViews.map((view) => (
            <button
              className={`panel-tab ${bottomViewId === view.id ? "panel-tab--active" : ""}`}
              data-selected={bottomViewId === view.id ? "true" : undefined}
              key={view.id}
              onClick={() => actions.setBottomViewId(view.id)}
              type="button"
            >
              {view.title}
            </button>
          ))}
        </div>
        <div className="panel-actions">
          <button className="toolbar-btn" type="button">
            <Icon className="icon-sm" name="filter_list" />
            <span>{activeTab?.kind === "tm" ? "TM" : "Project"}</span>
          </button>
          <div className="divider-v" />
          <div className="icon-group-tight">
            <button className="icon-btn" type="button">
              <Icon className="icon-sm" name="add" />
            </button>
            <button className="icon-btn" type="button">
              <Icon className="icon-sm" name="more_horiz" />
            </button>
            <button className="icon-btn" onClick={() => actions.togglePane("bottom")} type="button">
              <Icon className="icon-sm" name="close" />
            </button>
          </div>
        </div>
      </div>
      <ScrollContainer axis="y" className="bottom-panel__content">
        <div className="scaffold-message">
          Bottom panel scaffolding is live in OKP4. Comments, preview, and problems land in later
          OKPs.
        </div>
      </ScrollContainer>
      <div
        className="resize-handle resize-handle--top"
        onMouseDown={(event) => actions.beginResize("bottom", event)}
      />
    </section>
  );
}
