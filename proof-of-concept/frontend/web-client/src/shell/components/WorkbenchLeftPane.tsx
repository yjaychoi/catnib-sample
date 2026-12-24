import type { WorkbenchController } from "../../app/useWorkbenchController";
import { ExplorerView } from "../../features/projects/components/ExplorerView";
import { workflowInstanceKey } from "../../features/projects/model/workflowRoots";
import { StringsListView } from "../../features/strings-list/components/StringsListView";
import { TmManagementView } from "../../features/tm/components/TmManagementView";
import { Icon } from "../../shared/components/Icon";

export function WorkbenchLeftPane({ controller }: { controller: WorkbenchController }) {
  const {
    activeTab,
    currentProject,
    explorerFilter,
    selection,
    shell,
    stringsFilter,
    stringsRows,
    stringsRowsWindow,
    tmWindow,
    translationMemories,
    actions,
  } = controller;

  return (
    <aside className="left-pane" style={{ width: shell.left.size }}>
      <div className="sidebar-header">
        <span>{leftPaneTitle(shell.selectedActivity)}</span>
        <div className="icon-group-tight">
          {shell.selectedActivity === "explorer" ? (
            <>
              {currentProject ? (
                <button
                  className="icon-btn"
                  onClick={() => {
                    actions.setImportError(null);
                    actions.setDialogState({ kind: "import-document" });
                  }}
                  type="button"
                >
                  <Icon className="icon-sm" name="upload_file" />
                </button>
              ) : null}
              <button className="icon-btn" type="button">
                <Icon className="icon-sm" name="more_horiz" />
              </button>
            </>
          ) : shell.selectedActivity === "tm" ? (
            <>
              <button className="icon-btn" type="button">
                <Icon className="icon-sm" name="add" />
              </button>
              <button className="icon-btn" type="button">
                <Icon className="icon-sm" name="more_horiz" />
              </button>
            </>
          ) : (
            <button className="icon-btn" type="button">
              <Icon className="icon-sm" name="more_horiz" />
            </button>
          )}
        </div>
      </div>
      <div className="left-pane__body scroll-host">
        <label className="pane-filter">
          <Icon className="pane-filter__icon icon-sm" name="filter_list" />
          <input
            onChange={(event) => {
              if (shell.selectedActivity === "strings") {
                actions.setStringsFilter(event.target.value);
                return;
              }
              actions.setExplorerFilter(event.target.value);
            }}
            placeholder={
              shell.selectedActivity === "strings"
                ? "Filter strings..."
                : shell.selectedActivity === "tm"
                  ? "Filter TMs..."
                  : "Filter files..."
            }
            value={shell.selectedActivity === "strings" ? stringsFilter : explorerFilter}
          />
        </label>

        {shell.selectedActivity === "explorer" ? (
          <ExplorerView
            activeDocumentInstanceKey={
              activeTab?.kind === "document"
                ? workflowInstanceKey(activeTab.documentId, activeTab.stepId ?? undefined)
                : null
            }
            currentProject={currentProject}
            documents={controller.projectDocuments}
            onCreateTranslationStep={actions.openCreateTranslationStepDialog}
            onExportTranslationStep={actions.openExportStepDialog}
            onHandoffTranslationStep={(documentSummary, workflowRoot) =>
              void actions.handoffTranslationStep(documentSummary, workflowRoot)
            }
            onOpenDocument={actions.openDocumentTab}
            onOpenProjectDialog={() => actions.setDialogState({ kind: "switch-project" })}
          />
        ) : shell.selectedActivity === "strings" ? (
          <StringsListView
            activeTab={activeTab}
            onSelectRow={(row) => actions.setSelection({ id: row.id, kind: row.kind })}
            rows={stringsRows}
            rowsWindow={stringsRowsWindow}
            selectedRowId={selection?.id ?? null}
          />
        ) : (
          <TmManagementView
            currentTmId={activeTab?.kind === "tm" ? activeTab.tmId : null}
            onOpenTm={actions.openTmTab}
            tms={translationMemories}
            tmsWindow={tmWindow}
          />
        )}
      </div>
      <div
        className="resize-handle resize-handle--right"
        onMouseDown={(event) => actions.beginResize("left", event)}
      />
    </aside>
  );
}

function leftPaneTitle(activity: WorkbenchController["shell"]["selectedActivity"]): string {
  switch (activity) {
    case "strings":
      return "Strings List";
    case "tm":
      return "TM Management";
    default:
      return "Explorer";
  }
}
