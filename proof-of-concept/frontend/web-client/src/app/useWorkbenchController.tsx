import { useEffect, useMemo, useState } from "react";
import { useQueryClient } from "@tanstack/react-query";
import {
  getGetProjectDocumentEditorQueryKey,
  useJoinNextDocumentSegment,
  useCreateProject,
  useResegmentProjectDocument,
  useSplitDocumentSegment,
  type DocumentSegmentSummary,
  type DocumentSummary,
  type ProjectSummary,
} from "../api/generated";
import type { DocumentSourceToken } from "../features/documents/model/documentSourceTokens";
import type { StringsListRow } from "../features/strings-list/model/stringsList";
import type {
  TranslationMemorySummary,
  TranslationUnitSummary,
} from "../features/tm/model/tmTypes";
import {
  getAvailablePanelViews,
  type ActivityId,
  type PanelViewDescriptor,
  type PanelViewId,
  type ShellTab,
} from "../shell/state/shellTypes";
import {
  type DialogState,
  type PaneSide,
  type RowSelection,
  useWorkbenchStore,
} from "../shell/state/workbenchStore";
import { useDocumentTabData } from "./workbench/useDocumentTabData";
import { useImportWorkflow } from "./workbench/useImportWorkflow";
import { useProjectResources } from "./workbench/useProjectResources";
import { useStringsListData } from "./workbench/useStringsListData";
import { useTmTabData } from "./workbench/useTmTabData";
import { useWorkbenchShellState } from "./workbench/useWorkbenchShellState";

export interface WorkbenchController {
  activeDocumentBootstrap: ReturnType<typeof useDocumentTabData>["activeDocumentBootstrap"];
  activeDocumentContext: {
    documentId: string;
    projectId: string;
    segmentationId: string | null;
  } | null;
  activeDocumentError: string | null;
  activeDocumentLoading: boolean;
  activeTab: ShellTab | null;
  activeTmSummary: TranslationMemorySummary | null;
  activeTmUnits: TranslationUnitSummary[];
  activeTmUnitsLoading: boolean;
  bottomViewId: PanelViewId;
  bottomViews: PanelViewDescriptor[];
  createProjectPending: boolean;
  currentProject: ProjectSummary | null;
  dialogState: DialogState;
  documentInteractionBusy: boolean;
  documentInteractionError: string | null;
  documentInteractionNotice: string | null;
  documentRowsWindow: ReturnType<typeof useDocumentTabData>["documentRowsWindow"];
  explorerFilter: string;
  importError: string | null;
  importFiles: File[];
  importPending: boolean;
  importSourceLang: string;
  importTargetLang: string;
  isDesktopMode: boolean;
  pendingProjectName: string;
  projectDocuments: DocumentSummary[];
  projectDocumentsWindow: ReturnType<typeof useProjectResources>["projectDocumentsWindow"];
  projects: ProjectSummary[];
  projectsWindow: ReturnType<typeof useProjectResources>["projectsWindow"];
  selectedDocumentSegment: DocumentSegmentSummary | null;
  selectedProjectId: string | null;
  selectedTmUnit: TranslationUnitSummary | null;
  selection: RowSelection;
  shell: ReturnType<typeof useWorkbenchShellState>["shell"];
  stringsFilter: string;
  stringsRows: StringsListRow[];
  stringsRowsWindow: ReturnType<typeof useStringsListData>["stringsRowsWindow"];
  tmUnitsWindow: ReturnType<typeof useTmTabData>["tmUnitsWindow"];
  tmWindow: ReturnType<typeof useProjectResources>["tmWindow"];
  translationMemories: TranslationMemorySummary[];
  actions: {
    beginResize: (side: PaneSide, event: React.MouseEvent<HTMLDivElement>) => void;
    closeTab: (tabId: string) => void;
    handleCreateProjectSubmit: () => Promise<void>;
    handleImportSubmit: () => Promise<void>;
    joinNextDocumentSegment: (segmentId: string) => Promise<void>;
    openDocumentTab: (documentSummary: Pick<DocumentSummary, "id" | "name">) => void;
    openTmTab: (tm: TranslationMemorySummary) => void;
    resegmentDocument: () => Promise<void>;
    setBottomViewId: (viewId: PanelViewId) => void;
    setDialogState: (state: DialogState) => void;
    setActiveTabId: (tabId: string) => void;
    setExplorerFilter: (value: string) => void;
    setImportError: (value: string | null) => void;
    setImportFiles: (files: File[]) => void;
    setImportSourceLang: (value: string) => void;
    setImportTargetLang: (value: string) => void;
    setPendingProjectName: (value: string) => void;
    setSelection: (selection: RowSelection) => void;
    setSelectedProjectId: (projectId: string | null) => void;
    setStringsFilter: (value: string) => void;
    splitDocumentSegment: (segmentId: string, token: DocumentSourceToken) => Promise<void>;
    toggleLeftActivity: (activity: ActivityId) => void;
    togglePane: (side: PaneSide) => void;
    toggleTheme: () => void;
    toggleVariant: () => void;
  };
}

export function useWorkbenchController(): WorkbenchController {
  const queryClient = useQueryClient();
  const shellState = useWorkbenchShellState();
  const createProjectMutation = useCreateProject();
  const splitDocumentSegmentMutation = useSplitDocumentSegment();
  const joinNextDocumentSegmentMutation = useJoinNextDocumentSegment();
  const resegmentDocumentMutation = useResegmentProjectDocument();
  const storeActions = useWorkbenchStore((state) => state.actions);
  const isDesktopMode = Boolean(import.meta.env.VITE_API_URL);
  const [documentInteractionError, setDocumentInteractionError] = useState<string | null>(null);
  const [documentInteractionNotice, setDocumentInteractionNotice] = useState<string | null>(null);

  const projectResources = useProjectResources(
    shellState.shell.selectedProjectId,
    shellState.explorerFilter
  );

  const selectedProjectId =
    shellState.shell.selectedProjectId ?? projectResources.projects[0]?.id ?? null;

  useEffect(() => {
    if (shellState.shell.selectedProjectId !== selectedProjectId) {
      shellState.setSelectedProjectId(selectedProjectId);
    }
  }, [selectedProjectId, shellState]);

  const activeTab = useMemo(
    () => projectActiveTab(shellState.shell.openTabs, shellState.shell.activeTabId),
    [shellState.shell.activeTabId, shellState.shell.openTabs]
  );
  const activeDocumentTab = activeTab?.kind === "document" ? activeTab : null;
  const activeTmTab = activeTab?.kind === "tm" ? activeTab : null;

  const documentData = useDocumentTabData(activeDocumentTab);
  const tmData = useTmTabData(activeTmTab);
  const stringsData = useStringsListData({
    activeSegmentationId: documentData.activeSegmentationId,
    activeTab,
    selectedActivity: shellState.shell.selectedActivity,
    stringsFilter: shellState.stringsFilter,
  });

  const bottomViews = getAvailablePanelViews(
    "bottom",
    activeTab?.kind ?? null,
    activeTab?.bottomPanelViews ?? []
  );

  useEffect(() => {
    if (
      bottomViews.length > 0 &&
      !bottomViews.some((view) => view.id === shellState.bottomViewId)
    ) {
      storeActions.setBottomViewId(bottomViews[0].id);
    }
  }, [bottomViews, shellState.bottomViewId, storeActions]);

  useEffect(() => {
    if (activeTab == null) {
      shellState.setSelection(null);
      return;
    }

    if (activeTab.kind === "document") {
      const currentSelection =
        shellState.selection?.kind === "document" ? shellState.selection : null;
      const next =
        currentSelection &&
        (documentData.loadedDocumentRows.some((row) => row.segmentId === currentSelection.id) ||
          documentData.activeDocumentLoading)
          ? currentSelection
          : documentData.loadedDocumentRows[0]?.segmentId
            ? { id: documentData.loadedDocumentRows[0].segmentId, kind: "document" as const }
            : null;
      shellState.setSelection(next);
      return;
    }

    const next =
      shellState.selection?.kind === "tm" &&
      tmData.loadedTmUnits.some((row) => row.id === shellState.selection?.id)
        ? shellState.selection
        : tmData.loadedTmUnits[0]?.id
          ? { id: tmData.loadedTmUnits[0].id, kind: "tm" as const }
          : null;
    shellState.setSelection(next);
  }, [
    activeTab,
    documentData.activeDocumentLoading,
    documentData.loadedDocumentRows,
    shellState,
    tmData.loadedTmUnits,
  ]);

  const activeDocumentContext = activeDocumentTab
    ? {
        documentId: activeDocumentTab.documentId,
        projectId: activeDocumentTab.projectId,
        segmentationId: documentData.activeSegmentationId,
      }
    : null;

  const importWorkflow = useImportWorkflow({
    importFiles: shellState.importFiles,
    importSourceLang: shellState.importSourceLang,
    importTargetLang: shellState.importTargetLang,
    onImportFailure: shellState.actions.setImportError,
    onImportSuccess: (documents) => {
      documents.forEach((documentSummary) => {
        if (documentSummary.id) {
          storeActions.openDocumentTab(
            selectedProjectId ?? "",
            documentSummary.id,
            documentSummary.name ?? "Untitled document"
          );
        }
      });
      shellState.actions.setImportFiles([]);
      shellState.actions.setImportTargetLang("");
      shellState.actions.setDialogState(null);
    },
    projectId: selectedProjectId,
  });

  async function handleCreateProjectSubmit() {
    const trimmed = shellState.pendingProjectName.trim();
    if (!trimmed) {
      return;
    }

    const response = await createProjectMutation.mutateAsync({
      data: { name: trimmed },
    });
    const createdProject = response.data;

    await queryClient.invalidateQueries({ queryKey: ["projects"] });

    shellState.actions.setPendingProjectName("");
    shellState.actions.setDialogState(null);
    shellState.actions.setSelectedProjectId(createdProject.id ?? selectedProjectId);
    if (shellState.shell.selectedActivity === "explorer") {
      storeActions.setPaneVisibility("left", true);
    } else {
      shellState.actions.toggleLeftActivity("explorer");
    }
  }

  async function refreshActiveDocumentQueries() {
    if (!activeDocumentContext) {
      return;
    }

    await Promise.all([
      queryClient.invalidateQueries({
        queryKey: getGetProjectDocumentEditorQueryKey(
          activeDocumentContext.projectId,
          activeDocumentContext.documentId
        ),
      }),
      queryClient.invalidateQueries({
        queryKey: [
          "document-segments",
          activeDocumentContext.projectId,
          activeDocumentContext.documentId,
        ],
      }),
      queryClient.invalidateQueries({
        queryKey: [
          "strings-document-rows",
          activeDocumentContext.projectId,
          activeDocumentContext.documentId,
        ],
      }),
    ]);
  }

  async function handleSplitDocumentSegment(segmentId: string, token: DocumentSourceToken) {
    if (activeDocumentContext?.segmentationId == null) {
      return;
    }

    setDocumentInteractionError(null);
    setDocumentInteractionNotice(null);

    try {
      const response = await splitDocumentSegmentMutation.mutateAsync({
        data: {
          afterSourceTokenId: token.tokenId,
          canonicalOffset: token.endOffset,
          coordinateSpace: "UNICODE_CODE_POINT_END_EXCLUSIVE",
        },
        documentId: activeDocumentContext.documentId,
        projectId: activeDocumentContext.projectId,
        segmentationId: activeDocumentContext.segmentationId,
        segmentId,
      });

      const nextSelectionId = response.data.rightSegmentId ?? response.data.leftSegmentId ?? null;
      if (nextSelectionId) {
        shellState.actions.setSelection({ id: nextSelectionId, kind: "document" });
      }
      await refreshActiveDocumentQueries();
      setDocumentInteractionNotice(summariseDownstreamImpact(response.data));
    } catch (error) {
      setDocumentInteractionError(toErrorMessage(error));
    }
  }

  async function handleJoinNextDocumentSegment(segmentId: string) {
    if (activeDocumentContext?.segmentationId == null) {
      return;
    }

    setDocumentInteractionError(null);
    setDocumentInteractionNotice(null);

    try {
      const response = await joinNextDocumentSegmentMutation.mutateAsync({
        documentId: activeDocumentContext.documentId,
        projectId: activeDocumentContext.projectId,
        segmentationId: activeDocumentContext.segmentationId,
        segmentId,
      });

      if (response.data.mergedSegmentId) {
        shellState.actions.setSelection({ id: response.data.mergedSegmentId, kind: "document" });
      }
      await refreshActiveDocumentQueries();
      setDocumentInteractionNotice(summariseDownstreamImpact(response.data));
    } catch (error) {
      setDocumentInteractionError(toErrorMessage(error));
    }
  }

  async function handleResegmentDocument() {
    if (activeDocumentContext?.segmentationId == null) {
      return;
    }

    setDocumentInteractionError(null);
    setDocumentInteractionNotice(null);

    try {
      shellState.actions.setSelection(null);
      const response = await resegmentDocumentMutation.mutateAsync({
        documentId: activeDocumentContext.documentId,
        projectId: activeDocumentContext.projectId,
        segmentationId: activeDocumentContext.segmentationId,
      });

      await refreshActiveDocumentQueries();
      setDocumentInteractionNotice(summariseDownstreamImpact(response.data));
    } catch (error) {
      setDocumentInteractionError(toErrorMessage(error));
    }
  }

  const selectedDocumentSegment =
    shellState.selection?.kind === "document"
      ? (documentData.loadedDocumentRows.find(
          (row) => row.segmentId === shellState.selection?.id
        ) ?? null)
      : null;
  const selectedTmUnit =
    shellState.selection?.kind === "tm"
      ? (tmData.loadedTmUnits.find((row) => row.id === shellState.selection?.id) ?? null)
      : null;

  return {
    activeDocumentBootstrap: documentData.activeDocumentBootstrap,
    activeDocumentContext,
    activeDocumentError: documentData.activeDocumentError,
    activeDocumentLoading: documentData.activeDocumentLoading,
    activeTab,
    activeTmSummary: tmData.activeTmSummary,
    activeTmUnits: tmData.loadedTmUnits,
    activeTmUnitsLoading: tmData.activeTmUnitsLoading,
    bottomViewId: shellState.bottomViewId,
    bottomViews,
    createProjectPending: createProjectMutation.isPending,
    currentProject: projectResources.currentProject,
    dialogState: shellState.dialogState,
    documentInteractionBusy:
      splitDocumentSegmentMutation.isPending ||
      joinNextDocumentSegmentMutation.isPending ||
      resegmentDocumentMutation.isPending,
    documentInteractionError,
    documentInteractionNotice,
    documentRowsWindow: documentData.documentRowsWindow,
    explorerFilter: shellState.explorerFilter,
    importError: shellState.importError,
    importFiles: shellState.importFiles,
    importPending: importWorkflow.importPending,
    importSourceLang: shellState.importSourceLang,
    importTargetLang: shellState.importTargetLang,
    isDesktopMode,
    pendingProjectName: shellState.pendingProjectName,
    projectDocuments: projectResources.projectDocuments,
    projectDocumentsWindow: projectResources.projectDocumentsWindow,
    projects: projectResources.projects,
    projectsWindow: projectResources.projectsWindow,
    selectedDocumentSegment,
    selectedProjectId,
    selectedTmUnit,
    selection: shellState.selection,
    shell: shellState.shell,
    stringsFilter: shellState.stringsFilter,
    stringsRows: stringsData.stringsRows,
    stringsRowsWindow: stringsData.stringsRowsWindow,
    tmUnitsWindow: tmData.tmUnitsWindow,
    tmWindow: projectResources.tmWindow,
    translationMemories: projectResources.translationMemories,
    actions: {
      beginResize: shellState.beginResize,
      closeTab: storeActions.closeTab,
      handleCreateProjectSubmit,
      handleImportSubmit: importWorkflow.handleImportSubmit,
      joinNextDocumentSegment: handleJoinNextDocumentSegment,
      openDocumentTab: (documentSummary) => {
        if (!documentSummary.id || selectedProjectId == null) {
          return;
        }
        storeActions.openDocumentTab(
          selectedProjectId,
          documentSummary.id,
          documentSummary.name ?? "Untitled document"
        );
      },
      openTmTab: (tm) => {
        if (!tm.id) {
          return;
        }
        storeActions.openTmTab(tm.id, tm.name ?? "Untitled TM");
      },
      resegmentDocument: handleResegmentDocument,
      setActiveTabId: (tabId) => storeActions.setActiveTabId(tabId),
      setBottomViewId: storeActions.setBottomViewId,
      setDialogState: shellState.actions.setDialogState,
      setExplorerFilter: shellState.actions.setExplorerFilter,
      setImportError: shellState.actions.setImportError,
      setImportFiles: shellState.actions.setImportFiles,
      setImportSourceLang: shellState.actions.setImportSourceLang,
      setImportTargetLang: shellState.actions.setImportTargetLang,
      setPendingProjectName: shellState.actions.setPendingProjectName,
      setSelectedProjectId: shellState.actions.setSelectedProjectId,
      setSelection: shellState.actions.setSelection,
      setStringsFilter: shellState.actions.setStringsFilter,
      splitDocumentSegment: handleSplitDocumentSegment,
      toggleLeftActivity: shellState.actions.toggleLeftActivity,
      togglePane: shellState.actions.togglePane,
      toggleTheme: shellState.actions.toggleTheme,
      toggleVariant: shellState.actions.toggleVariant,
    },
  };
}

function projectActiveTab(openTabs: ShellTab[], activeTabId: string | null): ShellTab | null {
  return openTabs.find((tab) => tab.id === activeTabId) ?? null;
}

function summariseDownstreamImpact(result: {
  affectedStepIds?: string[];
  staleTranslationCount?: number;
}): string | null {
  const staleTranslationCount = result.staleTranslationCount ?? 0;
  const affectedStepCount = result.affectedStepIds?.length ?? 0;

  if (staleTranslationCount > 0) {
    return `${staleTranslationCount} downstream rows may require reconfirmation.`;
  }
  if (affectedStepCount > 0) {
    return `${affectedStepCount} downstream steps were marked for refresh.`;
  }
  return null;
}

function toErrorMessage(error: unknown): string {
  if (error instanceof Error) {
    return error.message;
  }
  return "Document interaction failed";
}
