import type { WorkbenchController } from "../../app/useWorkbenchController";
import { DocumentPane } from "../../features/documents/components/DocumentPane";
import { TmPane } from "../../features/tm/components/TmPane";
import { Icon } from "../../shared/components/Icon";

export function WorkbenchCenterPane({ controller }: { controller: WorkbenchController }) {
  const {
    activeDocumentBootstrap,
    activeDocumentError,
    activeDocumentLoading,
    activeTab,
    activeTmSummary,
    activeTmUnitsLoading,
    currentProject,
    documentRowsWindow,
    selection,
    shell,
    tmUnitsWindow,
    actions,
  } = controller;

  return (
    <main className="center-shell">
      <div className="toolbar-strip">
        <div className="breadcrumbs">
          {buildBreadcrumbs(currentProject?.name ?? "projects", activeTab?.title ?? null).map(
            (crumb, index) => (
              <span className="breadcrumbs__segment" key={`${crumb}-${index}`}>
                {index > 0 ? (
                  <Icon className="breadcrumbs__icon icon-sm" name="chevron_right" />
                ) : null}
                <span>{crumb}</span>
              </span>
            )
          )}
        </div>
        <div className="toolbar-actions">
          <button className="toolbar-btn" type="button">
            <Icon className="icon-sm" name="filter_list" />
            <span>Filter rows</span>
          </button>
          <div className="divider-v" />
          <button className="toolbar-btn" type="button">
            <Icon className="icon-sm" name="sort" />
            <span>Sort by ID</span>
          </button>
          <div className="divider-v" />
          <button className="toolbar-btn" type="button">
            <Icon className="icon-sm" name="search" />
            <span>Search</span>
          </button>
        </div>
      </div>

      <div className="center-canvas">
        {activeTab == null ? (
          <EmptyWorkbenchState />
        ) : activeTab.kind === "document" ? (
          <DocumentPane
            bootstrap={activeDocumentBootstrap}
            error={activeDocumentError}
            isLoading={activeDocumentLoading}
            layoutVariant={shell.layoutVariant}
            onSelectRow={(row) =>
              row.segmentId
                ? actions.setSelection({ id: row.segmentId, kind: "document" })
                : undefined
            }
            rowsWindow={documentRowsWindow}
            selectedRowId={selection?.kind === "document" ? selection.id : null}
          />
        ) : (
          <TmPane
            isLoading={activeTmUnitsLoading}
            layoutVariant={shell.layoutVariant}
            onSelectRow={(row) =>
              row.id ? actions.setSelection({ id: row.id, kind: "tm" }) : undefined
            }
            selectedRowId={selection?.kind === "tm" ? selection.id : null}
            tm={activeTmSummary}
            unitsWindow={tmUnitsWindow}
          />
        )}
      </div>
    </main>
  );
}

function EmptyWorkbenchState() {
  return (
    <div className="empty-workbench">
      <div className="empty-workbench__eyebrow">Shared Editor Shell</div>
      <p>Select a document from the Explorer or a TM from TM Management.</p>
    </div>
  );
}

function buildBreadcrumbs(projectName: string, activeTitle: string | null): string[] {
  if (!activeTitle) {
    return [projectName];
  }
  return [projectName, ...activeTitle.split("/").filter(Boolean)];
}
