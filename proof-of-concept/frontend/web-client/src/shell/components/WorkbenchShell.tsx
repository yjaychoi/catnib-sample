import type { WorkbenchController } from "../../app/useWorkbenchController";
import { Icon } from "../../shared/components/Icon";
import { ActivityBar } from "./ActivityBar";
import { WorkbenchBottomPanel } from "./WorkbenchBottomPanel";
import { WorkbenchCenterPane } from "./WorkbenchCenterPane";
import { WorkbenchDialogs } from "./WorkbenchDialogs";
import { WorkbenchEditorTabs } from "./WorkbenchEditorTabs";
import { WorkbenchHeader } from "./WorkbenchHeader";
import { WorkbenchLeftPane } from "./WorkbenchLeftPane";
import { WorkbenchRightPane } from "./WorkbenchRightPane";

export function WorkbenchShell({ controller }: { controller: WorkbenchController }) {
  const { activeTab, activeTmSummary, documentRowsWindow, shell, tmUnitsWindow } = controller;

  return (
    <div className="workbench-root">
      <ActivityBar controller={controller} />

      <div className="workbench-shell">
        <WorkbenchHeader controller={controller} />

        <div className="workbench-body">
          {shell.left.visible ? <WorkbenchLeftPane controller={controller} /> : null}

          <div className="center-shell-stack">
            <WorkbenchEditorTabs controller={controller} />
            <WorkbenchCenterPane controller={controller} />
            <WorkbenchBottomPanel controller={controller} />
          </div>

          {shell.right.visible ? <WorkbenchRightPane controller={controller} /> : null}
        </div>

        <footer className="status-bar">
          <div className="status-bar__group">
            <div className="status-pill">
              <Icon className="icon-sm" name="check" />
              <span>Ready</span>
            </div>
            <div className="status-pill">
              <Icon className="icon-sm" name="cloud_done" />
              <span>{controller.isDesktopMode ? "Desktop" : "Live"}</span>
            </div>
            <div className="status-pill">
              <Icon className="icon-xs" name="cancel" />
              <span>0 Errors</span>
            </div>
            <div className="status-pill">
              <Icon className="icon-xs" name="warning" />
              <span>
                {activeTab?.kind === "document"
                  ? `${documentRowsWindow.total} document rows`
                  : `${tmUnitsWindow.total} TM rows`}
              </span>
            </div>
          </div>
          <div className="status-bar__group">
            <div className="status-pill">{shell.layoutVariant}</div>
            <div className="status-pill">
              {activeTab?.kind === "document"
                ? `${controller.activeDocumentBootstrap?.document?.sourceLang ?? "--"} -> workflow`
                : `${activeTmSummary?.sourceLang ?? "--"} -> ${activeTmSummary?.targetLangs?.[0] ?? "--"}`}
            </div>
          </div>
        </footer>
      </div>

      <WorkbenchDialogs controller={controller} />
    </div>
  );
}
