import type { WorkbenchController } from "../../app/useWorkbenchController";
import { DocumentPane } from "../../features/documents/components/DocumentPane";
import { TmPane } from "../../features/tm/components/TmPane";
import { Icon } from "../../shared/components/Icon";

export function WorkbenchCenterPane({ controller }: { controller: WorkbenchController }) {
  const {
    activeDocumentBootstrap,
    activeDocumentContext,
    activeDocumentError,
    activeDocumentLoading,
    activeStepDetail,
    activeStepError,
    activeStepLoading,
    activeTab,
    activeTmSummary,
    activeTmUnitsLoading,
    activeWorkflowLabel,
    currentProject,
    documentInteractionBusy,
    documentInteractionError,
    documentInteractionNotice,
    documentRowsWindow,
    selection,
    shell,
    stepRowsBySegmentId,
    stepWorkflowBusy,
    tmUnitsWindow,
    actions,
  } = controller;

  return (
    <main className="center-shell">
      <div className="toolbar-strip">
        <div className="breadcrumbs">
          {buildBreadcrumbs(
            currentProject?.name ?? "projects",
            activeTab?.title ?? null,
            activeWorkflowLabel
          ).map((crumb, index) => (
            <span className="breadcrumbs__segment" key={`${crumb.label}-${index}`}>
              {index > 0 ? (
                <Icon className="breadcrumbs__icon icon-sm" name="chevron_right" />
              ) : null}
              <span className={crumb.kind === "workflow" ? "breadcrumbs__workflow" : undefined}>
                {crumb.label}
              </span>
            </span>
          ))}
        </div>
        <div className="toolbar-actions">
          {activeTab?.kind === "document" ? (
            <>
              <button
                className="toolbar-btn"
                disabled={documentInteractionBusy || activeDocumentContext?.segmentationId == null}
                onClick={() => void actions.resegmentDocument()}
                type="button"
              >
                <Icon className="icon-sm" name="sync" />
                <span>{documentInteractionBusy ? "Resegmenting..." : "Resegment"}</span>
              </button>
              <div className="divider-v" />
            </>
          ) : null}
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

      {activeTab?.kind === "document" && (documentInteractionError || documentInteractionNotice) ? (
        <div
          className={`document-toolbar-feedback ${
            documentInteractionError ? "document-toolbar-feedback--error" : ""
          }`}
        >
          {documentInteractionError ?? documentInteractionNotice}
        </div>
      ) : null}

      <div className="center-canvas">
        {activeTab == null ? (
          <EmptyWorkbenchState />
        ) : activeTab.kind === "document" ? (
          <DocumentPane
            bootstrap={activeDocumentBootstrap}
            documentInteractionBusy={documentInteractionBusy}
            error={activeDocumentError}
            isLoading={activeDocumentLoading}
            layoutVariant={shell.layoutVariant}
            onConfirmTranslationStepRow={(segmentId, targetText, nextSegmentId) =>
              actions.confirmTranslationStepRow(segmentId, targetText, nextSegmentId)
            }
            onJoinNextRow={(row) =>
              row.segmentId ? actions.joinNextDocumentSegment(row.segmentId) : Promise.resolve()
            }
            onSelectRow={(row) =>
              row.segmentId
                ? actions.setSelection({ id: row.segmentId, kind: "document" })
                : undefined
            }
            onSplitRowToken={(row, token) =>
              row.segmentId ? actions.splitDocumentSegment(row.segmentId, token) : Promise.resolve()
            }
            onUpdateTranslationStepDraft={(segmentId, targetText) =>
              actions.updateTranslationStepDraft(segmentId, targetText)
            }
            rowsWindow={documentRowsWindow}
            selectedRowId={selection?.kind === "document" ? selection.id : null}
            stepDetail={activeStepDetail}
            stepEditingEnabled={activeDocumentContext?.stepId != null && activeStepError == null}
            stepError={activeStepError}
            stepLoading={activeStepLoading}
            stepRowsBySegmentId={stepRowsBySegmentId}
            stepWorkflowBusy={stepWorkflowBusy}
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

function buildBreadcrumbs(
  projectName: string,
  activeTitle: string | null,
  workflowLabel: string | null
): Array<{ kind: "path" | "workflow"; label: string }> {
  if (!activeTitle) {
    return [{ kind: "path", label: projectName }];
  }
  const pathParts = [projectName, ...activeTitle.split("/").filter(Boolean)].map((label) => ({
    kind: "path" as const,
    label,
  }));
  return workflowLabel ? [...pathParts, { kind: "workflow", label: workflowLabel }] : pathParts;
}
