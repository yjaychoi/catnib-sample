import type { WorkbenchController } from "../../app/useWorkbenchController";
import { MetadataPane } from "../../shared/components/MetadataPane";
import { Icon } from "../../shared/components/Icon";

export function WorkbenchRightPane({ controller }: { controller: WorkbenchController }) {
  const {
    activeDocumentBootstrap,
    activeTab,
    activeTmSummary,
    selectedDocumentSegment,
    selectedTmUnit,
    shell,
    actions,
  } = controller;

  if (!shell.right.visible) {
    return null;
  }

  return (
    <aside className="right-pane" style={{ width: shell.right.size }}>
      <div className="sidebar-header">
        <span>{activeTab?.kind === "tm" ? "Entry Metadata" : "Metadata"}</span>
        <button className="icon-btn" type="button">
          <Icon className="icon-sm" name="more_horiz" />
        </button>
      </div>
      <MetadataPane
        documentBootstrap={activeDocumentBootstrap}
        documentContext={
          activeTab?.kind === "document"
            ? {
                documentId: activeTab.documentId,
                projectId: activeTab.projectId,
              }
            : null
        }
        selectedDocumentSegment={selectedDocumentSegment}
        selectedTmUnit={selectedTmUnit}
        tm={activeTmSummary}
      />
      <div
        className="resize-handle resize-handle--left"
        onMouseDown={(event) => actions.beginResize("right", event)}
      />
    </aside>
  );
}
