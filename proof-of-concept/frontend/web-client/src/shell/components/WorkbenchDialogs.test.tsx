import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { WorkbenchDialogs } from "./WorkbenchDialogs";
import type { WorkbenchController } from "../../app/useWorkbenchController";

function createController(): WorkbenchController {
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
    currentProject: { id: "project-1", name: "Catnib Docs" },
    dialogState: {
      defaultFileName: "proof-en-US.docx",
      defaultPath: "validation-targets/proof.docx",
      documentId: "document-1",
      documentName: "validation-targets/proof.docx",
      kind: "export-step",
      projectId: "project-1",
      stepId: "step-en",
      workflowLabel: "ko-KR > en-US",
      workflowOptions: [
        { stepId: "step-en", workflowLabel: "ko-KR > en-US" },
        { stepId: "step-fr", workflowLabel: "en-US > fr-FR" },
      ],
    },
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
      activeTabId: null,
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
      handleExportStepSubmit: vi.fn().mockResolvedValue(undefined),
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

describe("WorkbenchDialogs", () => {
  it("renders export workflow language and path selection and submits them", async () => {
    const user = userEvent.setup();
    const controller = createController();

    render(<WorkbenchDialogs controller={controller} />);

    expect(screen.getByDisplayValue("validation-targets/proof.docx")).not.toBeNull();
    expect(screen.getByLabelText(/language/i)).not.toBeNull();

    fireEvent.change(screen.getByLabelText(/language/i), { target: { value: "step-fr" } });
    fireEvent.change(screen.getByLabelText(/export path/i), {
      target: { value: "exports/final" },
    });
    fireEvent.change(screen.getByLabelText(/file name/i), {
      target: { value: "proof-fr-FR.docx" },
    });
    await user.click(screen.getByRole("button", { name: /download export/i }));

    await waitFor(() =>
      expect(controller.actions.handleExportStepSubmit).toHaveBeenCalledWith({
        exportPath: "exports/final",
        fileName: "proof-fr-FR.docx",
        stepId: "step-fr",
      })
    );
  });
});
