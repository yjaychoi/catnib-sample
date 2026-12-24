import { useEffect, useMemo, useState } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { isAxiosError } from "axios";
import {
  documentIoService,
  getGetTranslationStepQueryKey as getTranslationStepQueryKey,
  getGetProjectDocumentEditorQueryKey,
  getTranslationStep,
  useConfirmTranslationStepRow,
  useJoinNextDocumentSegment,
  useJoinNextTranslationStepSourceSegment,
  useCreateProject,
  useCreateTranslationStep,
  useCreateTranslationStepExport,
  useGetTranslationStep,
  useHandoffTranslationStep,
  useResegmentProjectDocument,
  useResegmentTranslationStepSource,
  useSplitDocumentSegment,
  useSplitTranslationStepSourceSegment,
  useUpdateTranslationStepDraft,
  type CreateTranslationStepCommand,
  type DocumentSegmentSummary,
  type DocumentSummary,
  type DocumentWorkflowRootSummary,
  type ProjectSummary,
  type TranslationStepDetail,
  type TranslationStepRowSummary,
} from "../api/generated";
import {
  BlobTransferExecutionError,
  createBlobTransferClient,
  normalizeBlobTransferDescriptor,
} from "../api/storage/blobTransferClient";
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

const blobTransferClient = createBlobTransferClient();

export interface WorkbenchController {
  activeDocumentBootstrap: ReturnType<typeof useDocumentTabData>["activeDocumentBootstrap"];
  activeDocumentContext: {
    documentId: string;
    projectId: string;
    segmentationId: string | null;
    stepId: string | null;
  } | null;
  activeDocumentError: string | null;
  activeDocumentLoading: boolean;
  activeStepDetail: TranslationStepDetail | null;
  activeStepError: string | null;
  activeStepLoading: boolean;
  activeTab: ShellTab | null;
  activeTmSummary: TranslationMemorySummary | null;
  activeTmUnits: TranslationUnitSummary[];
  activeTmUnitsLoading: boolean;
  activeWorkflowLabel: string | null;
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
  stepWorkflowBusy: boolean;
  stepRowsBySegmentId: ReadonlyMap<string, TranslationStepRowSummary>;
  tmUnitsWindow: ReturnType<typeof useTmTabData>["tmUnitsWindow"];
  tmWindow: ReturnType<typeof useProjectResources>["tmWindow"];
  translationMemories: TranslationMemorySummary[];
  actions: {
    beginResize: (side: PaneSide, event: React.MouseEvent<HTMLDivElement>) => void;
    closeTab: (tabId: string) => void;
    handleCreateProjectSubmit: () => Promise<void>;
    handleCreateStepSubmit: (payload: { name?: string; targetLang: string }) => Promise<void>;
    handleExportStepSubmit: (payload: {
      exportPath?: string;
      fileName?: string;
      stepId?: string;
    }) => Promise<void>;
    handleImportSubmit: () => Promise<void>;
    handoffTranslationStep: (
      documentSummary: DocumentSummary,
      workflowRoot: DocumentWorkflowRootSummary
    ) => Promise<void>;
    joinNextDocumentSegment: (segmentId: string) => Promise<void>;
    openCreateTranslationStepDialog: (
      documentSummary: DocumentSummary,
      workflowRoot: DocumentWorkflowRootSummary,
      mode: "pivot" | "target"
    ) => Promise<void>;
    openDocumentTab: (
      documentSummary: Pick<DocumentSummary, "id" | "name">,
      workflowRoot?: DocumentWorkflowRootSummary
    ) => void;
    openExportStepDialog: (
      documentSummary: DocumentSummary,
      workflowRoot: DocumentWorkflowRootSummary
    ) => void;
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
    updateTranslationStepDraft: (segmentId: string, targetText: string) => Promise<void>;
    confirmTranslationStepRow: (
      segmentId: string,
      targetText: string,
      nextSegmentId?: string | null
    ) => Promise<void>;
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
  const createTranslationStepMutation = useCreateTranslationStep();
  const createTranslationStepExportMutation = useCreateTranslationStepExport();
  const updateDraftMutation = useUpdateTranslationStepDraft();
  const confirmTranslationStepMutation = useConfirmTranslationStepRow();
  const handoffTranslationStepMutation = useHandoffTranslationStep();
  const splitDocumentSegmentMutation = useSplitDocumentSegment();
  const splitTranslationStepSourceSegmentMutation = useSplitTranslationStepSourceSegment();
  const joinNextDocumentSegmentMutation = useJoinNextDocumentSegment();
  const joinNextTranslationStepSourceSegmentMutation = useJoinNextTranslationStepSourceSegment();
  const resegmentDocumentMutation = useResegmentProjectDocument();
  const resegmentTranslationStepSourceMutation = useResegmentTranslationStepSource();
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

  const activeStepQuery = useGetTranslationStep(
    activeDocumentTab?.projectId ?? "",
    activeDocumentTab?.documentId ?? "",
    activeDocumentTab?.stepId ?? "",
    {
      query: {
        enabled: activeDocumentTab?.stepId != null,
        staleTime: 30_000,
      },
    }
  );
  const activeStepDetail = activeStepQuery.data?.data ?? null;
  const activeStepError =
    activeStepQuery.error instanceof Error ? activeStepQuery.error.message : null;
  const preferredSegmentationId = activeStepDetail?.step?.sourceSegmentationId ?? null;
  const waitingForStepSourceSegmentation =
    activeDocumentTab?.stepId != null &&
    activeStepQuery.isLoading &&
    activeStepDetail?.step?.sourceSegmentationId == null;
  const documentData = useDocumentTabData(
    activeDocumentTab,
    preferredSegmentationId,
    waitingForStepSourceSegmentation
  );
  const stepRowsBySegmentId = useMemo(() => {
    const next = new Map<string, TranslationStepRowSummary>();
    for (const row of activeStepDetail?.rows ?? []) {
      if (row.sourceSegmentId) {
        next.set(row.sourceSegmentId, row);
      }
    }
    return next;
  }, [activeStepDetail]);
  const tmData = useTmTabData(activeTmTab);
  const stringsData = useStringsListData({
    activeSegmentationId: documentData.activeSegmentationId,
    activeTab,
    selectedActivity: shellState.shell.selectedActivity,
    stepRowsBySegmentId,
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
        stepId: activeDocumentTab.stepId,
      }
    : null;
  const activeWorkflowLabel = activeDocumentTab?.workflowLabel ?? null;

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
            documentSummary.name ?? "Untitled document",
            {
              stepId: documentSummary.initialTranslationStepId ?? null,
              workflowLabel: documentSummary.workflowLabel ?? null,
            }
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

    const documentStepPrefix = `/api/projects/${activeDocumentContext.projectId}/documents/${activeDocumentContext.documentId}/translation-steps/`;
    const documentEditorKey = `/api/projects/${activeDocumentContext.projectId}/documents/${activeDocumentContext.documentId}/editor`;
    const documentSegmentsPrefix = `/api/projects/${activeDocumentContext.projectId}/documents/${activeDocumentContext.documentId}/segmentations/`;

    const invalidations: Promise<unknown>[] = [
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
      queryClient.invalidateQueries({
        queryKey: ["project-documents", activeDocumentContext.projectId],
      }),
      queryClient.invalidateQueries({
        predicate: (query) => {
          const head = query.queryKey[0];
          return typeof head === "string" && head === documentEditorKey;
        },
      }),
      queryClient.invalidateQueries({
        predicate: (query) => {
          const head = query.queryKey[0];
          return typeof head === "string" && head.startsWith(documentStepPrefix);
        },
      }),
      queryClient.invalidateQueries({
        predicate: (query) => {
          const head = query.queryKey[0];
          return typeof head === "string" && head.startsWith(documentSegmentsPrefix);
        },
      }),
    ];

    await Promise.all(invalidations);
  }

  async function handleSplitDocumentSegment(segmentId: string, token: DocumentSourceToken) {
    if (activeDocumentContext?.segmentationId == null) {
      return;
    }

    setDocumentInteractionError(null);
    setDocumentInteractionNotice(null);

    try {
      const response =
        activeDocumentContext.stepId == null
          ? await splitDocumentSegmentMutation.mutateAsync({
              data: {
                afterSourceTokenId: token.tokenId,
                canonicalOffset: token.endOffset,
                coordinateSpace: "UNICODE_CODE_POINT_END_EXCLUSIVE",
              },
              documentId: activeDocumentContext.documentId,
              projectId: activeDocumentContext.projectId,
              segmentationId: activeDocumentContext.segmentationId,
              segmentId,
            })
          : await splitTranslationStepSourceSegmentMutation.mutateAsync({
              data: {
                afterSourceTokenId: token.tokenId,
                canonicalOffset: token.endOffset,
                coordinateSpace: "UNICODE_CODE_POINT_END_EXCLUSIVE",
              },
              documentId: activeDocumentContext.documentId,
              projectId: activeDocumentContext.projectId,
              segmentationId: activeDocumentContext.segmentationId,
              segmentId,
              stepId: activeDocumentContext.stepId,
            });

      const nextSelectionId = response.data.rightSegmentId ?? response.data.leftSegmentId ?? null;
      if (nextSelectionId) {
        shellState.actions.setSelection({ id: nextSelectionId, kind: "document" });
      }
      await refreshActiveDocumentQueries();
      setDocumentInteractionNotice(
        summariseAffectedStepImpact(activeDocumentContext?.stepId ?? null, response.data)
      );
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
      const response =
        activeDocumentContext.stepId == null
          ? await joinNextDocumentSegmentMutation.mutateAsync({
              documentId: activeDocumentContext.documentId,
              projectId: activeDocumentContext.projectId,
              segmentationId: activeDocumentContext.segmentationId,
              segmentId,
            })
          : await joinNextTranslationStepSourceSegmentMutation.mutateAsync({
              documentId: activeDocumentContext.documentId,
              projectId: activeDocumentContext.projectId,
              segmentationId: activeDocumentContext.segmentationId,
              segmentId,
              stepId: activeDocumentContext.stepId,
            });
      if (response.data.mergedSegmentId) {
        shellState.actions.setSelection({ id: response.data.mergedSegmentId, kind: "document" });
      }
      await refreshActiveDocumentQueries();
      setDocumentInteractionNotice(
        summariseAffectedStepImpact(activeDocumentContext?.stepId ?? null, response.data)
      );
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
      const response =
        activeDocumentContext.stepId == null
          ? await resegmentDocumentMutation.mutateAsync({
              documentId: activeDocumentContext.documentId,
              projectId: activeDocumentContext.projectId,
              segmentationId: activeDocumentContext.segmentationId,
            })
          : await resegmentTranslationStepSourceMutation.mutateAsync({
              documentId: activeDocumentContext.documentId,
              projectId: activeDocumentContext.projectId,
              segmentationId: activeDocumentContext.segmentationId,
              stepId: activeDocumentContext.stepId,
            });
      await refreshActiveDocumentQueries();
      setDocumentInteractionNotice(
        summariseAffectedStepImpact(activeDocumentContext?.stepId ?? null, response.data)
      );
    } catch (error) {
      setDocumentInteractionError(toErrorMessage(error));
    }
  }

  function openDocumentTabForWorkflowRoot(
    documentSummary: Pick<DocumentSummary, "id" | "name">,
    workflowRoot?: DocumentWorkflowRootSummary
  ) {
    if (!documentSummary.id || selectedProjectId == null) {
      return;
    }
    storeActions.openDocumentTab(
      selectedProjectId,
      documentSummary.id,
      documentSummary.name ?? "Untitled document",
      workflowRoot
        ? {
            stepId: workflowRoot.stepId ?? null,
            workflowLabel: workflowRootLabel(workflowRoot),
          }
        : undefined
    );
  }

  async function resolveSourceBranchId(
    documentSummary: DocumentSummary,
    workflowRoot: DocumentWorkflowRootSummary,
    mode: "pivot" | "target"
  ): Promise<string> {
    if (mode === "target" && !workflowRoot.stepId) {
      if (!documentSummary.sourceBranchId) {
        throw new Error("Document source branch is unavailable for this workflow root.");
      }
      return documentSummary.sourceBranchId;
    }

    if (!selectedProjectId || !documentSummary.id || !workflowRoot.stepId) {
      throw new Error("Workflow root is missing the translation step required for this action.");
    }

    const detailResponse = await getTranslationStep(
      selectedProjectId,
      documentSummary.id,
      workflowRoot.stepId
    );
    const step = detailResponse.data.step;
    const branchId =
      mode === "pivot" ? (step?.targetBranchId ?? null) : (step?.sourceBranchId ?? null);
    if (!branchId) {
      throw new Error("Workflow root branch details are unavailable for this translation action.");
    }
    return branchId;
  }

  async function handleOpenCreateTranslationStepDialog(
    documentSummary: DocumentSummary,
    workflowRoot: DocumentWorkflowRootSummary,
    mode: "pivot" | "target"
  ) {
    if (!selectedProjectId || !documentSummary.id) {
      return;
    }

    setDocumentInteractionError(null);
    try {
      const sourceBranchId = await resolveSourceBranchId(documentSummary, workflowRoot, mode);
      shellState.actions.setDialogState({
        documentId: documentSummary.id,
        documentName: documentSummary.name ?? "Untitled document",
        kind: "create-step",
        mode,
        projectId: selectedProjectId,
        sourceBranchId,
        sourceLang:
          mode === "pivot"
            ? (workflowRoot.targetLang ?? documentSummary.sourceLang ?? "--")
            : (workflowRoot.sourceLang ?? documentSummary.sourceLang ?? "--"),
        stepId: workflowRoot.stepId ?? null,
        workflowLabel: workflowRootLabel(workflowRoot),
      });
    } catch (error) {
      setDocumentInteractionError(toErrorMessage(error));
    }
  }

  async function handleCreateStepSubmit(payload: { name?: string; targetLang: string }) {
    const dialogState = shellState.dialogState;
    if (dialogState?.kind !== "create-step") {
      throw new Error("Translation creation dialog is not active.");
    }

    const targetLang = payload.targetLang.trim();
    if (!targetLang) {
      throw new Error("Target language is required.");
    }

    const command: CreateTranslationStepCommand = {
      name: payload.name?.trim() || undefined,
      sourceBranchId: dialogState.sourceBranchId,
      targetLang,
    };

    const response = await createTranslationStepMutation.mutateAsync({
      data: command,
      documentId: dialogState.documentId,
      projectId: dialogState.projectId,
    });

    await queryClient.invalidateQueries({
      queryKey: ["project-documents", dialogState.projectId],
    });
    await queryClient.invalidateQueries({
      queryKey: getGetProjectDocumentEditorQueryKey(dialogState.projectId, dialogState.documentId),
    });

    storeActions.openDocumentTab(
      dialogState.projectId,
      dialogState.documentId,
      dialogState.documentName,
      {
        stepId: response.data.stepId ?? null,
        workflowLabel: `${dialogState.sourceLang} > ${response.data.targetLang ?? targetLang}`,
      }
    );
    shellState.actions.setDialogState(null);
  }

  async function handleUpdateTranslationStepDraft(segmentId: string, targetText: string) {
    if (
      activeDocumentContext?.stepId == null ||
      activeDocumentContext.projectId == null ||
      activeDocumentContext.documentId == null
    ) {
      return;
    }

    try {
      await updateDraftMutation.mutateAsync({
        data: { targetText },
        documentId: activeDocumentContext.documentId,
        projectId: activeDocumentContext.projectId,
        segmentId,
        stepId: activeDocumentContext.stepId,
      });
      setDocumentInteractionError(null);
      await refreshActiveDocumentQueries();
    } catch (error) {
      setDocumentInteractionError(`Draft not saved: ${toErrorMessage(error)}`);
      throw error;
    }
  }

  async function handleConfirmTranslationStepRow(
    segmentId: string,
    targetText: string,
    nextSegmentId?: string | null
  ) {
    if (
      activeDocumentContext?.stepId == null ||
      activeDocumentContext.projectId == null ||
      activeDocumentContext.documentId == null
    ) {
      return;
    }

    setDocumentInteractionError(null);
    setDocumentInteractionNotice(null);

    try {
      await confirmTranslationStepMutation.mutateAsync({
        data: { targetText },
        documentId: activeDocumentContext.documentId,
        projectId: activeDocumentContext.projectId,
        segmentId,
        stepId: activeDocumentContext.stepId,
      });
      await refreshActiveDocumentQueries();
      if (nextSegmentId) {
        shellState.actions.setSelection({ id: nextSegmentId, kind: "document" });
      }
    } catch (error) {
      setDocumentInteractionError(toErrorMessage(error));
      throw error;
    }
  }

  async function handleHandoffTranslationStep(
    documentSummary: DocumentSummary,
    workflowRoot: DocumentWorkflowRootSummary
  ) {
    if (!selectedProjectId || !documentSummary.id || !workflowRoot.stepId) {
      return;
    }

    setDocumentInteractionError(null);
    setDocumentInteractionNotice(null);

    try {
      const response = await handoffTranslationStepMutation.mutateAsync({
        documentId: documentSummary.id,
        projectId: selectedProjectId,
        stepId: workflowRoot.stepId,
      });
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["project-documents", selectedProjectId] }),
        queryClient.invalidateQueries({
          queryKey: getGetProjectDocumentEditorQueryKey(selectedProjectId, documentSummary.id),
        }),
        queryClient.invalidateQueries({
          queryKey: getTranslationStepQueryKey(
            selectedProjectId,
            documentSummary.id,
            workflowRoot.stepId
          ),
        }),
      ]);
      setDocumentInteractionNotice(
        response.data.status === "MATERIALIZED"
          ? `Handoff complete for ${workflowRootLabel(workflowRoot)}.`
          : "Handoff completed."
      );
    } catch (error) {
      setDocumentInteractionError(toErrorMessage(error));
    }
  }

  function handleOpenExportStepDialog(
    documentSummary: DocumentSummary,
    workflowRoot: DocumentWorkflowRootSummary
  ) {
    if (!selectedProjectId || !documentSummary.id || !workflowRoot.stepId) {
      return;
    }

    const workflowOptions = exportWorkflowOptions(documentSummary, workflowRoot);
    shellState.actions.setDialogState({
      defaultFileName: documentSummary.name?.split("/").filter(Boolean).at(-1) ?? "export",
      defaultPath: defaultExportPath(documentSummary.name ?? ""),
      documentId: documentSummary.id,
      documentName: documentSummary.name ?? "Untitled document",
      kind: "export-step",
      projectId: selectedProjectId,
      stepId: workflowRoot.stepId,
      workflowLabel: workflowRootLabel(workflowRoot),
      workflowOptions,
    });
  }

  async function handleExportStepSubmit(payload: {
    exportPath?: string;
    fileName?: string;
    stepId?: string;
  }) {
    const dialogState = shellState.dialogState;
    if (dialogState?.kind !== "export-step") {
      throw new Error("Export dialog is not active.");
    }
    const selectedStepId = payload.stepId?.trim() || dialogState.stepId;
    const requestedFileName = joinExportPath(
      payload.exportPath ?? dialogState.defaultPath,
      payload.fileName?.trim() || dialogState.defaultFileName
    );

    const exportResponse = await createTranslationStepExportMutation.mutateAsync({
      data: {
        fileName: requestedFileName || undefined,
      },
      documentId: dialogState.documentId,
      projectId: dialogState.projectId,
      stepId: selectedStepId,
    });
    const exportArtifactId = exportResponse.data.exportArtifactId;
    if (!exportArtifactId) {
      throw new Error("Export artifact ID was missing from the export response.");
    }

    const descriptorResponse = await documentIoService.issue(
      dialogState.projectId,
      dialogState.documentId,
      selectedStepId,
      exportArtifactId
    );
    const transferResult = await blobTransferClient.execute(
      normalizeBlobTransferDescriptor(descriptorResponse.data.descriptor ?? {}),
      { responseType: "arraybuffer" }
    );
    if (!transferResult.bodyBytes) {
      throw new Error("Export download did not return any file bytes.");
    }

    downloadBlob(
      exportResponse.data.fileName ?? dialogState.defaultFileName,
      transferResult.bodyBytes,
      transferResult.headers["content-type"] ?? "application/octet-stream"
    );

    await Promise.all([
      queryClient.invalidateQueries({
        queryKey: ["project-documents", dialogState.projectId],
      }),
      queryClient.invalidateQueries({
        queryKey: getGetProjectDocumentEditorQueryKey(
          dialogState.projectId,
          dialogState.documentId
        ),
      }),
      queryClient.invalidateQueries({
        queryKey: getTranslationStepQueryKey(
          dialogState.projectId,
          dialogState.documentId,
          selectedStepId
        ),
      }),
    ]);
    shellState.actions.setDialogState(null);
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
  const stepWorkflowBusy =
    createTranslationStepMutation.isPending ||
    updateDraftMutation.isPending ||
    confirmTranslationStepMutation.isPending ||
    handoffTranslationStepMutation.isPending ||
    createTranslationStepExportMutation.isPending;

  return {
    activeDocumentBootstrap: documentData.activeDocumentBootstrap,
    activeDocumentContext,
    activeDocumentError: documentData.activeDocumentError,
    activeDocumentLoading: documentData.activeDocumentLoading,
    activeStepDetail,
    activeStepError,
    activeStepLoading: activeStepQuery.isLoading,
    activeTab,
    activeTmSummary: tmData.activeTmSummary,
    activeTmUnits: tmData.loadedTmUnits,
    activeTmUnitsLoading: tmData.activeTmUnitsLoading,
    activeWorkflowLabel,
    bottomViewId: shellState.bottomViewId,
    bottomViews,
    createProjectPending: createProjectMutation.isPending,
    currentProject: projectResources.currentProject,
    dialogState: shellState.dialogState,
    documentInteractionBusy:
      splitDocumentSegmentMutation.isPending ||
      splitTranslationStepSourceSegmentMutation.isPending ||
      joinNextDocumentSegmentMutation.isPending ||
      joinNextTranslationStepSourceSegmentMutation.isPending ||
      resegmentDocumentMutation.isPending ||
      resegmentTranslationStepSourceMutation.isPending,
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
    stepWorkflowBusy,
    stepRowsBySegmentId,
    tmUnitsWindow: tmData.tmUnitsWindow,
    tmWindow: projectResources.tmWindow,
    translationMemories: projectResources.translationMemories,
    actions: {
      beginResize: shellState.beginResize,
      closeTab: storeActions.closeTab,
      handleCreateStepSubmit,
      handleExportStepSubmit,
      handleCreateProjectSubmit,
      handleImportSubmit: importWorkflow.handleImportSubmit,
      handoffTranslationStep: handleHandoffTranslationStep,
      joinNextDocumentSegment: handleJoinNextDocumentSegment,
      openCreateTranslationStepDialog: handleOpenCreateTranslationStepDialog,
      openDocumentTab: openDocumentTabForWorkflowRoot,
      openExportStepDialog: handleOpenExportStepDialog,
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
      updateTranslationStepDraft: handleUpdateTranslationStepDraft,
      confirmTranslationStepRow: handleConfirmTranslationStepRow,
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

function summariseAffectedStepImpact(
  currentStepId: string | null,
  result: {
    affectedStepIds?: string[];
    staleTranslationCount?: number;
  }
): string | null {
  const affectedStepIds = result.affectedStepIds ?? [];
  const staleTranslationCount = result.staleTranslationCount ?? 0;
  const affectedStepCount = affectedStepIds.length;
  const downstreamAffectedStepCount =
    currentStepId == null
      ? affectedStepCount
      : affectedStepIds.filter((stepId) => stepId !== currentStepId).length;

  if (staleTranslationCount > 0) {
    return `${staleTranslationCount} affected confirmed row${
      staleTranslationCount === 1 ? "" : "s"
    } may require reconfirmation.`;
  }
  if (downstreamAffectedStepCount > 0) {
    return `${downstreamAffectedStepCount} dependent step${
      downstreamAffectedStepCount === 1 ? "" : "s"
    } ${downstreamAffectedStepCount === 1 ? "was" : "were"} updated to reflect the new source segmentation.`;
  }
  return null;
}

function toErrorMessage(error: unknown): string {
  if (error instanceof BlobTransferExecutionError) {
    return error.message;
  }
  if (isAxiosError<{ message?: string }>(error) && error.response?.data?.message) {
    return error.response.data.message;
  }
  if (error instanceof Error) {
    return error.message;
  }
  return "Document interaction failed";
}

function workflowRootLabel(workflowRoot: DocumentWorkflowRootSummary): string {
  return `${workflowRoot.sourceLang ?? "--"} > ${workflowRoot.targetLang ?? "--"}`;
}

function exportWorkflowOptions(
  documentSummary: DocumentSummary,
  workflowRoot: DocumentWorkflowRootSummary
): Array<{ stepId: string; workflowLabel: string }> {
  const current =
    workflowRoot.stepId == null
      ? []
      : [{ stepId: workflowRoot.stepId, workflowLabel: workflowRootLabel(workflowRoot) }];
  const others =
    documentSummary.workflowRoots
      ?.filter(
        (candidate) =>
          candidate.stepId != null &&
          candidate.stepId !== workflowRoot.stepId &&
          (candidate.exportReady ?? candidate.handoffComplete)
      )
      .map((candidate) => ({
        stepId: candidate.stepId ?? "",
        workflowLabel: workflowRootLabel(candidate),
      })) ?? [];
  return [...current, ...others];
}

function defaultExportPath(documentName: string): string {
  const parts = documentName.split("/").filter(Boolean);
  return parts.length > 1 ? parts.slice(0, -1).join("/") : "";
}

function joinExportPath(exportPath: string | undefined, fileName: string): string {
  const normalizedPath = exportPath?.trim().replace(/^\/+|\/+$/g, "") ?? "";
  const normalizedFileName = fileName.trim();
  if (!normalizedPath) {
    return normalizedFileName;
  }
  return `${normalizedPath}/${normalizedFileName}`;
}

function downloadBlob(fileName: string, bytes: Uint8Array, contentType: string) {
  if (typeof document === "undefined" || typeof URL === "undefined") {
    return;
  }

  const blobBytes = new Uint8Array(bytes.byteLength);
  blobBytes.set(bytes);
  const blob = new Blob([blobBytes], { type: contentType });
  const objectUrl = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = objectUrl;
  link.download = fileName;
  link.click();
  URL.revokeObjectURL(objectUrl);
}
