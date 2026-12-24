import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { WorkbenchEditorTabs } from "./WorkbenchEditorTabs";
import type { WorkbenchController } from "../../app/useWorkbenchController";

function createController(activeTabId = "document:project-1:document-1"): WorkbenchController {
  return {
    activeDocumentBootstrap: null,
    activeDocumentContext: null,
    activeDocumentError: null,
    activeDocumentLoading: false,
    activeStepDetail: null,
    activeStepError: null,
    activeStepLoading: false,
    activeTab: null,
    activeTmSummary: null,
    activeTmUnits: [],
    activeTmUnitsLoading: false,
    activeWorkflowLabel: null,
    bottomViewId: "comments",
    bottomViews: [],
    createProjectPending: false,
    currentProject: null,
    dialogState: null,
    documentInteractionBusy: false,
    documentInteractionError: null,
    documentInteractionNotice: null,
    documentRowsWindow: emptyWindow(),
    explorerFilter: "",
    importError: null,
    importFiles: [],
    importPending: false,
    importSourceLang: "ko-KR",
    importTargetLang: "",
    isDesktopMode: false,
    pendingProjectName: "",
    projectDocuments: [],
    projectDocumentsWindow: emptyWindow(),
    projects: [],
    projectsWindow: emptyWindow(),
    selectedDocumentSegment: null,
    selectedProjectId: null,
    selectedTmUnit: null,
    selection: null,
    shell: {
      activeTabId,
      bottom: { size: 192, visible: true },
      layoutVariant: "traditional",
      left: { size: 224, visible: true },
      openTabs: [
        {
          bottomPanelViews: ["preview", "comments", "problems"],
          documentId: "document-1",
          id: "document:project-1:document-1",
          kind: "document",
          projectId: "project-1",
          rightPaneKind: "metadata",
          stepId: null,
          title: "manual.xliff",
          workflowLabel: null,
        },
        {
          bottomPanelViews: ["comments", "metadata"],
          id: "tm:tm-1",
          kind: "tm",
          rightPaneKind: "metadata",
          title: "Legal_2023_Q4",
          tmId: "tm-1",
        },
      ],
      projectTabsByProjectId: {},
      right: { size: 256, visible: true },
      selectedActivity: "explorer",
      selectedProjectId: "project-1",
      theme: "dark",
    },
    stringsFilter: "",
    stringsRows: [],
    stringsRowsWindow: emptyWindow(),
    stepRowsBySegmentId: new Map(),
    stepWorkflowBusy: false,
    tmUnitsWindow: emptyWindow(),
    tmWindow: emptyWindow(),
    translationMemories: [],
    actions: {
      beginResize: vi.fn(),
      closeTab: vi.fn(),
      confirmTranslationStepRow: vi.fn(),
      handleCreateStepSubmit: vi.fn(),
      handleExportStepSubmit: vi.fn(),
      handleCreateProjectSubmit: vi.fn(),
      handleImportSubmit: vi.fn(),
      handoffTranslationStep: vi.fn(),
      joinNextDocumentSegment: vi.fn(),
      openCreateTranslationStepDialog: vi.fn(),
      openDocumentTab: vi.fn(),
      openExportStepDialog: vi.fn(),
      openTmTab: vi.fn(),
      resegmentDocument: vi.fn(),
      setActiveTabId: vi.fn(),
      setBottomViewId: vi.fn(),
      setDialogState: vi.fn(),
      setExplorerFilter: vi.fn(),
      setImportError: vi.fn(),
      setImportFiles: vi.fn(),
      setImportSourceLang: vi.fn(),
      setImportTargetLang: vi.fn(),
      setPendingProjectName: vi.fn(),
      setSelectedProjectId: vi.fn(),
      setSelection: vi.fn(),
      setStringsFilter: vi.fn(),
      splitDocumentSegment: vi.fn(),
      updateTranslationStepDraft: vi.fn(),
      toggleLeftActivity: vi.fn(),
      togglePane: vi.fn(),
      toggleTheme: vi.fn(),
      toggleVariant: vi.fn(),
    },
  };
}

function emptyWindow() {
  return {
    hasItems: false,
    hasNextPage: false,
    isFetchingNextPage: false,
    isLoading: false,
    items: [],
    loadedItems: [],
    loadMoreForIndex: vi.fn(),
    total: 0,
  };
}

describe("WorkbenchEditorTabs", () => {
  it("keeps close actions on real buttons without hijacking tab activation", async () => {
    const user = userEvent.setup();
    const controller = createController();

    render(<WorkbenchEditorTabs controller={controller} />);

    await user.click(screen.getByRole("button", { name: /close manual\.xliff/i }));

    expect(controller.actions.closeTab).toHaveBeenCalledWith("document:project-1:document-1");
    expect(controller.actions.setActiveTabId).not.toHaveBeenCalled();
  });

  it("scrolls the active tab into view when tab activation changes off-screen", () => {
    const { rerender } = render(<WorkbenchEditorTabs controller={createController()} />);

    const tablist = screen.getByRole("tablist");
    const [documentTab, tmTab] = screen.getAllByRole("tab");
    const scrollTo = vi.fn();

    Object.defineProperty(tablist, "clientWidth", { configurable: true, value: 160 });
    Object.defineProperty(tablist, "scrollWidth", { configurable: true, value: 320 });
    Object.defineProperty(tablist, "scrollLeft", {
      configurable: true,
      writable: true,
      value: 0,
    });
    Object.defineProperty(tablist, "scrollTo", { configurable: true, value: scrollTo });
    Object.defineProperty(documentTab, "offsetLeft", { configurable: true, value: 0 });
    Object.defineProperty(documentTab, "offsetWidth", { configurable: true, value: 120 });
    Object.defineProperty(tmTab, "offsetLeft", { configurable: true, value: 140 });
    Object.defineProperty(tmTab, "offsetWidth", { configurable: true, value: 140 });

    rerender(<WorkbenchEditorTabs controller={createController("tm:tm-1")} />);

    expect(scrollTo).toHaveBeenCalledWith({ left: 152, behavior: "auto" });
  });
});
