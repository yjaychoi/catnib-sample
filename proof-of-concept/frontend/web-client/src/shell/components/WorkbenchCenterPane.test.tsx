import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { WorkbenchCenterPane } from "./WorkbenchCenterPane";
import type { WorkbenchController } from "../../app/useWorkbenchController";

function createController(): WorkbenchController {
  return {
    activeDocumentBootstrap: null,
    activeDocumentContext: {
      documentId: "document-1",
      projectId: "project-1",
      segmentationId: "seg-1",
      stepId: "step-1",
    },
    activeDocumentError: null,
    activeDocumentLoading: false,
    activeStepDetail: null,
    activeStepError: null,
    activeStepLoading: false,
    activeTab: {
      bottomPanelViews: ["comments"],
      documentId: "document-1",
      id: "document:project-1:document-1:step-1",
      kind: "document",
      projectId: "project-1",
      rightPaneKind: "metadata",
      stepId: "step-1",
      title: "manual.xliff",
      workflowLabel: "ko-KR > en-US",
    },
    activeTmSummary: null,
    activeTmUnits: [],
    activeTmUnitsLoading: false,
    activeWorkflowLabel: "ko-KR > en-US",
    bottomViewId: "comments",
    bottomViews: [],
    createProjectPending: false,
    currentProject: { id: "project-1", name: "Catnib Docs" },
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
    selectedProjectId: "project-1",
    selectedTmUnit: null,
    selection: null,
    shell: {
      activeTabId: "document:project-1:document-1:step-1",
      bottom: { size: 192, visible: true },
      layoutVariant: "longform",
      left: { size: 224, visible: true },
      openTabs: [],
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
      handleCreateProjectSubmit: vi.fn(),
      handleCreateStepSubmit: vi.fn(),
      handleExportStepSubmit: vi.fn(),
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
      toggleLeftActivity: vi.fn(),
      togglePane: vi.fn(),
      toggleTheme: vi.fn(),
      toggleVariant: vi.fn(),
      updateTranslationStepDraft: vi.fn(),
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

describe("WorkbenchCenterPane", () => {
  it("renders active workflow context in breadcrumbs without adding duplicate workflow buttons", () => {
    render(<WorkbenchCenterPane controller={createController()} />);

    expect(screen.getByText("Catnib Docs")).not.toBeNull();
    expect(screen.getByText("manual.xliff")).not.toBeNull();
    expect(screen.getByText("ko-KR > en-US")).not.toBeNull();
    expect(screen.queryByRole("button", { name: /ko-KR > en-US/i })).toBeNull();
    expect(screen.queryByRole("button", { name: /^source$/i })).toBeNull();
  });

  it("keeps resegment available on step-bound lanes", () => {
    render(<WorkbenchCenterPane controller={createController()} />);

    const resegmentButton = screen.getByRole("button", { name: /resegment/i });
    expect(resegmentButton.hasAttribute("disabled")).toBe(false);
  });
});
