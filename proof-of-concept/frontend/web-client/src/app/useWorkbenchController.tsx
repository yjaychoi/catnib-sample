import {
  startTransition,
  useDeferredValue,
  useEffect,
  useMemo,
  useState,
  type MouseEvent as ReactMouseEvent,
} from "react";
import { useQueryClient } from "@tanstack/react-query";
import {
  documentIoService,
  tmService,
  useCreateProject,
  useCreateProjectDocumentImport,
  useGetProjectDocumentEditor,
  useGetProjectDocuments,
  useGetProjects,
  type DocumentEditorBootstrap,
  type DocumentSegmentSummary,
  type DocumentSummary,
  type ProjectSummary,
} from "../api/generated";
import {
  BlobTransferExecutionError,
  createBlobTransferClient,
  type BlobTransferDescriptor as ClientBlobTransferDescriptor,
} from "../api/storage/blobTransferClient";
import {
  buildDocumentStringsListRows,
  buildTmStringsListRows,
  type StringsListRow,
} from "../features/strings-list/model/stringsList";
import type {
  TranslationMemorySummary,
  TranslationUnitSummary,
} from "../features/tm/model/tmTypes";
import {
  BOTTOM_PANE_MIN_SIZE,
  LEFT_PANE_MIN_SIZE,
  createDocumentTab,
  createTmTab,
  getAvailablePanelViews,
  type ActivityId,
  type PanelViewDescriptor,
  type PanelViewId,
  type ProjectWorkspaceSnapshot,
  type ShellSnapshot,
  type ShellTab,
} from "../shell/state/shellTypes";
import { loadShellSnapshot, saveShellSnapshot } from "../shell/state/shellPersistence";

const blobTransferClient = createBlobTransferClient();
// Interim OKP4 seam: preserve project-scoped workspaces locally until backend-owned
// per-user/per-project persistence lands.
const STORAGE = typeof window === "undefined" ? undefined : window.localStorage;
const RIGHT_PANE_MIN_SIZE = 200;

export type DialogState =
  | { kind: "create-project" }
  | { kind: "switch-project" }
  | { kind: "import-document" }
  | null;

export type RowSelection = { id: string; kind: "document" } | { id: string; kind: "tm" } | null;

type PaneSide = "left" | "right" | "bottom";

export interface WorkbenchController {
  activeDocumentBootstrap: DocumentEditorBootstrap | null;
  activeDocumentError: string | null;
  activeDocumentLoading: boolean;
  activeTab: ShellTab | null;
  activeTmSummary: TranslationMemorySummary | null;
  activeTmUnits: TranslationUnitSummary[];
  activeTmUnitsLoading: boolean;
  bottomViewId: PanelViewId;
  bottomViews: PanelViewDescriptor[];
  currentProject: ProjectSummary | null;
  dialogState: DialogState;
  explorerFilter: string;
  importError: string | null;
  importFiles: File[];
  importPending: boolean;
  importSourceLang: string;
  importTargetLang: string;
  isDesktopMode: boolean;
  pendingProjectName: string;
  projectDocuments: DocumentSummary[];
  projects: ProjectSummary[];
  selectedDocumentSegment: DocumentSegmentSummary | null;
  selectedProjectId: string | null;
  selectedTmUnit: TranslationUnitSummary | null;
  selection: RowSelection;
  shell: ShellSnapshot;
  stringsFilter: string;
  stringsRows: StringsListRow[];
  translationMemories: TranslationMemorySummary[];
  visibleDocumentRows: DocumentSegmentSummary[];
  visibleExplorerDocuments: DocumentSummary[];
  visibleTms: TranslationMemorySummary[];
  visibleTmRows: TranslationUnitSummary[];
  createProjectPending: boolean;
  actions: {
    beginResize: (side: PaneSide, event: ReactMouseEvent<HTMLDivElement>) => void;
    closeTab: (tabId: string) => void;
    handleCreateProjectSubmit: () => Promise<void>;
    handleImportSubmit: () => Promise<void>;
    openDocumentTab: (documentSummary: Pick<DocumentSummary, "id" | "name">) => void;
    openTmTab: (tm: TranslationMemorySummary) => void;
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
    toggleLeftActivity: (activity: ActivityId) => void;
    togglePane: (side: PaneSide) => void;
    toggleTheme: () => void;
    toggleVariant: () => void;
  };
}

export function useWorkbenchController(): WorkbenchController {
  const queryClient = useQueryClient();
  const [shell, setShell] = useState<ShellSnapshot>(() => loadShellSnapshot(STORAGE));
  const [dialogState, setDialogState] = useState<DialogState>(null);
  const [pendingProjectName, setPendingProjectName] = useState("");
  const [importFiles, setImportFiles] = useState<File[]>([]);
  const [importSourceLang, setImportSourceLang] = useState("ko-KR");
  const [importTargetLang, setImportTargetLang] = useState("");
  const [importError, setImportError] = useState<string | null>(null);
  const [explorerFilter, setExplorerFilter] = useState("");
  const [stringsFilter, setStringsFilter] = useState("");
  const [bottomViewId, setBottomViewId] = useState<PanelViewId>("comments");
  const [selection, setSelection] = useState<RowSelection>(null);

  const deferredExplorerFilter = useDeferredValue(explorerFilter);
  const deferredStringsFilter = useDeferredValue(stringsFilter);
  const isDesktopMode = Boolean(import.meta.env.VITE_API_URL);

  const projectsQuery = useGetProjects({
    dir: "ASC",
    limit: 200,
    sort: "NAME",
  });
  const tmQuery = tmService.useGetTranslationMemories({
    dir: "ASC",
    limit: 200,
    sort: "NAME",
  });
  const createProjectMutation = useCreateProject();
  const importUploadMutation = documentIoService.useIssueProjectDocumentImportUpload();
  const createDocumentImportMutation = useCreateProjectDocumentImport();

  const projects = useMemo(
    () => projectsQuery.data?.data?.items ?? [],
    [projectsQuery.data?.data?.items]
  );
  const translationMemories = useMemo(
    () => (tmQuery.data?.data?.items ?? []) as TranslationMemorySummary[],
    [tmQuery.data?.data?.items]
  );

  const selectedProjectId =
    shell.selectedProjectId && projects.some((project) => project.id === shell.selectedProjectId)
      ? shell.selectedProjectId
      : (projects[0]?.id ?? null);

  const projectDocumentsQuery = useGetProjectDocuments(
    selectedProjectId ?? "",
    {
      dir: "ASC",
      limit: 200,
      sort: "NAME",
    },
    {
      query: {
        enabled: selectedProjectId != null,
      },
    }
  );
  const projectDocuments = projectDocumentsQuery.data?.data?.items ?? [];
  const currentProject = projects.find((project) => project.id === selectedProjectId) ?? null;

  const activeTab = shell.openTabs.find((tab) => tab.id === shell.activeTabId) ?? null;
  const activeDocumentTab = activeTab?.kind === "document" ? activeTab : null;
  const activeTmTab = activeTab?.kind === "tm" ? activeTab : null;

  const activeDocumentQuery = useGetProjectDocumentEditor(
    activeDocumentTab?.projectId ?? "",
    activeDocumentTab?.documentId ?? "",
    {
      query: {
        enabled: activeDocumentTab != null,
        staleTime: 30_000,
      },
    }
  );
  const activeDocumentBootstrap = activeDocumentQuery.data?.data ?? null;

  const activeTmUnitsQuery = tmService.useGetTranslationUnits(
    activeTmTab?.tmId ?? "",
    {
      dir: "DESC",
      limit: 200,
      sort: "CREATED_AT",
    },
    {
      query: {
        enabled: activeTmTab != null,
      },
    }
  );
  const activeTmUnits = useMemo(
    () => (activeTmUnitsQuery.data?.data?.items ?? []) as TranslationUnitSummary[],
    [activeTmUnitsQuery.data?.data?.items]
  );
  const activeTmSummary = translationMemories.find((tm) => tm.id === activeTmTab?.tmId) ?? null;

  const visibleDocumentRows = filterDocumentRows(
    activeDocumentBootstrap?.segments?.items,
    deferredStringsFilter
  );
  const visibleTmRows = filterTmRows(activeTmUnits, deferredStringsFilter);
  const stringsRows =
    activeTab?.kind === "document"
      ? buildDocumentStringsListRows(visibleDocumentRows)
      : activeTab?.kind === "tm"
        ? buildTmStringsListRows(visibleTmRows)
        : [];

  const bottomViews = getAvailablePanelViews(
    "bottom",
    activeTab?.kind ?? null,
    activeTab?.bottomPanelViews ?? []
  );

  useEffect(() => {
    saveShellSnapshot(shell, STORAGE);
  }, [shell]);

  useEffect(() => {
    if (typeof document === "undefined") {
      return;
    }
    document.documentElement.classList.toggle("dark", shell.theme === "dark");
    document.documentElement.style.colorScheme = shell.theme;
  }, [shell.theme]);

  useEffect(() => {
    if (shell.selectedProjectId === selectedProjectId) {
      return;
    }
    setShell((previous) => switchProjectWorkspace(previous, selectedProjectId));
  }, [selectedProjectId, shell.selectedProjectId]);

  useEffect(() => {
    if (bottomViews.length === 0) {
      return;
    }
    if (!bottomViews.some((view) => view.id === bottomViewId)) {
      setBottomViewId(bottomViews[0].id);
    }
  }, [bottomViewId, bottomViews]);

  useEffect(() => {
    if (activeTab == null) {
      setSelection(null);
      return;
    }

    if (activeTab.kind === "document") {
      const documentRows = activeDocumentBootstrap?.segments?.items ?? [];
      const next =
        selection?.kind === "document" && documentRows.some((row) => row.segmentId === selection.id)
          ? selection
          : documentRows[0]?.segmentId
            ? { id: documentRows[0].segmentId, kind: "document" as const }
            : null;
      setSelection(next);
      return;
    }

    const next =
      selection?.kind === "tm" && activeTmUnits.some((row) => row.id === selection.id)
        ? selection
        : activeTmUnits[0]?.id
          ? { id: activeTmUnits[0].id, kind: "tm" as const }
          : null;
    setSelection(next);
  }, [activeDocumentBootstrap, activeTab, activeTmUnits, selection]);

  function updateShell(updater: (previous: ShellSnapshot) => ShellSnapshot) {
    setShell((previous) => updater(previous));
  }

  async function handleCreateProjectSubmit() {
    const trimmed = pendingProjectName.trim();
    if (!trimmed) {
      return;
    }

    const response = await createProjectMutation.mutateAsync({
      data: { name: trimmed },
    });
    const createdProject = response.data;
    await queryClient.invalidateQueries({ queryKey: ["/api/projects"] });
    setPendingProjectName("");
    setDialogState(null);
    setShell((previous) =>
      switchProjectWorkspace(
        {
          ...previous,
          selectedActivity: "explorer",
        },
        createdProject.id ?? previous.selectedProjectId
      )
    );
  }

  async function handleImportSubmit() {
    if (selectedProjectId == null || importFiles.length === 0) {
      return;
    }
    setImportError(null);

    try {
      const importedDocuments: Array<Pick<DocumentSummary, "id" | "name">> = [];

      for (const file of importFiles) {
        const documentName = importDocumentName(file);
        const blobPath = buildImportBlobPath(documentName);
        const contentType = file.type || "application/octet-stream";

        const uploadResponse = await importUploadMutation.mutateAsync({
          data: {
            blobPath,
            contentLength: file.size,
            contentType,
          },
          projectId: selectedProjectId,
        });

        if (!uploadResponse.data.descriptor) {
          throw new Error("Import upload descriptor was missing from the control-plane response");
        }

        await blobTransferClient.execute(normaliseDescriptor(uploadResponse.data.descriptor), {
          body: file,
          retries: 1,
        });

        const createResponse = await createDocumentImportMutation.mutateAsync({
          data: {
            blobPath,
            documentName,
            sourceLang: importSourceLang.trim(),
            targetLang: importTargetLang.trim() || undefined,
          },
          projectId: selectedProjectId,
        });

        importedDocuments.push({
          id: createResponse.data.documentId,
          name: documentName,
        });
      }

      await Promise.all([
        queryClient.invalidateQueries({
          queryKey: [`/api/projects/${selectedProjectId}/documents`],
        }),
        queryClient.invalidateQueries({ queryKey: ["/api/projects"] }),
      ]);

      startTransition(() => {
        importedDocuments.forEach((documentSummary) => openDocumentTab(documentSummary));
      });
      setImportFiles([]);
      setImportTargetLang("");
      setDialogState(null);
    } catch (error) {
      if (error instanceof BlobTransferExecutionError) {
        setImportError(error.message);
        return;
      }
      setImportError(error instanceof Error ? error.message : "Import failed");
    }
  }

  function toggleLeftActivity(activity: ActivityId) {
    updateShell((previous) => {
      if (previous.selectedActivity === activity) {
        return {
          ...previous,
          left: { ...previous.left, visible: !previous.left.visible },
        };
      }

      return {
        ...previous,
        left: { ...previous.left, visible: true },
        selectedActivity: activity,
      };
    });
  }

  function togglePane(side: PaneSide) {
    updateShell((previous) => ({
      ...previous,
      [side]: {
        ...previous[side],
        visible: !previous[side].visible,
      },
    }));
  }

  function beginResize(side: PaneSide, event: ReactMouseEvent<HTMLDivElement>) {
    event.preventDefault();

    const startX = event.clientX;
    const startY = event.clientY;
    const startSize =
      side === "left" ? shell.left.size : side === "right" ? shell.right.size : shell.bottom.size;
    const min =
      side === "left"
        ? LEFT_PANE_MIN_SIZE
        : side === "right"
          ? RIGHT_PANE_MIN_SIZE
          : BOTTOM_PANE_MIN_SIZE;

    document.body.classList.add("is-resizing");

    function handleMouseMove(nativeEvent: MouseEvent) {
      const delta =
        side === "left"
          ? nativeEvent.clientX - startX
          : side === "right"
            ? startX - nativeEvent.clientX
            : startY - nativeEvent.clientY;
      const proposedSize = Math.round(startSize + delta);

      updateShell((previous) => {
        if (proposedSize < min / 2) {
          return {
            ...previous,
            [side]: { ...previous[side], visible: false },
          };
        }
        return {
          ...previous,
          [side]: {
            ...previous[side],
            size: Math.max(min, proposedSize),
            visible: true,
          },
        };
      });
    }

    function handleMouseUp() {
      document.removeEventListener("mousemove", handleMouseMove);
      document.removeEventListener("mouseup", handleMouseUp);
      document.body.classList.remove("is-resizing");
    }

    document.addEventListener("mousemove", handleMouseMove);
    document.addEventListener("mouseup", handleMouseUp);
  }

  function openDocumentTab(documentSummary: Pick<DocumentSummary, "id" | "name">) {
    if (!documentSummary.id || selectedProjectId == null) {
      return;
    }
    const documentId = documentSummary.id;
    const projectId = selectedProjectId;

    startTransition(() => {
      updateShell((previous) => {
        const nextTab = createDocumentTab(
          projectId,
          documentId,
          documentSummary.name ?? "Untitled document"
        );
        const existing = previous.openTabs.find((tab) => tab.id === nextTab.id);
        const openTabs = existing ? previous.openTabs : [...previous.openTabs, nextTab];
        return saveCurrentProjectWorkspace(
          {
            ...previous,
            activeTabId: nextTab.id,
            openTabs,
            selectedActivity: "explorer",
          },
          projectId
        );
      });
    });
  }

  function openTmTab(tm: TranslationMemorySummary) {
    if (!tm.id) {
      return;
    }
    const tmId = tm.id;

    startTransition(() => {
      updateShell((previous) => {
        const nextTab = createTmTab(tmId, tm.name ?? "Untitled TM");
        const existing = previous.openTabs.find((tab) => tab.id === nextTab.id);
        const openTabs = existing ? previous.openTabs : [...previous.openTabs, nextTab];
        return saveCurrentProjectWorkspace(
          {
            ...previous,
            activeTabId: nextTab.id,
            openTabs,
            selectedActivity: "tm",
          },
          previous.selectedProjectId
        );
      });
    });
  }

  function closeTab(tabId: string) {
    updateShell((previous) => {
      const index = previous.openTabs.findIndex((tab) => tab.id === tabId);
      if (index < 0) {
        return previous;
      }

      const openTabs = previous.openTabs.filter((tab) => tab.id !== tabId);
      const activeTabId =
        previous.activeTabId === tabId
          ? (openTabs[index]?.id ?? openTabs[index - 1]?.id ?? null)
          : previous.activeTabId;

      return saveCurrentProjectWorkspace(
        { ...previous, activeTabId, openTabs },
        previous.selectedProjectId
      );
    });
  }

  const selectedDocumentSegment =
    selection?.kind === "document"
      ? ((activeDocumentBootstrap?.segments?.items ?? []).find(
          (row) => row.segmentId === selection.id
        ) ?? null)
      : null;
  const selectedTmUnit =
    selection?.kind === "tm"
      ? (activeTmUnits.find((row) => row.id === selection.id) ?? null)
      : null;

  const visibleExplorerDocuments = projectDocuments.filter((documentSummary) =>
    matchesFilter(documentSummary.name ?? "", deferredExplorerFilter)
  );
  const visibleTms = translationMemories.filter((tm) =>
    matchesFilter(tm.name ?? "", deferredExplorerFilter)
  );

  return {
    activeDocumentBootstrap,
    activeDocumentError:
      activeDocumentQuery.error instanceof Error ? activeDocumentQuery.error.message : null,
    activeDocumentLoading: activeDocumentQuery.isLoading,
    activeTab,
    activeTmSummary,
    activeTmUnits,
    activeTmUnitsLoading: activeTmUnitsQuery.isLoading,
    bottomViewId,
    bottomViews,
    createProjectPending: createProjectMutation.isPending,
    currentProject,
    dialogState,
    explorerFilter,
    importError,
    importFiles,
    importPending: importUploadMutation.isPending || createDocumentImportMutation.isPending,
    importSourceLang,
    importTargetLang,
    isDesktopMode,
    pendingProjectName,
    projectDocuments,
    projects,
    selectedDocumentSegment,
    selectedProjectId,
    selectedTmUnit,
    selection,
    shell,
    stringsFilter,
    stringsRows,
    translationMemories,
    visibleDocumentRows,
    visibleExplorerDocuments,
    visibleTmRows,
    visibleTms,
    actions: {
      beginResize,
      closeTab,
      handleCreateProjectSubmit,
      handleImportSubmit,
      openDocumentTab,
      openTmTab,
      setBottomViewId,
      setDialogState,
      setActiveTabId: (tabId) =>
        updateShell((previous) =>
          saveCurrentProjectWorkspace(
            { ...previous, activeTabId: tabId },
            previous.selectedProjectId
          )
        ),
      setExplorerFilter,
      setImportError,
      setImportFiles,
      setImportSourceLang,
      setImportTargetLang,
      setPendingProjectName,
      setSelection,
      setSelectedProjectId: (projectId) =>
        updateShell((previous) => switchProjectWorkspace(previous, projectId)),
      setStringsFilter,
      toggleLeftActivity,
      togglePane,
      toggleTheme: () =>
        updateShell((previous) => ({
          ...previous,
          theme: previous.theme === "dark" ? "light" : "dark",
        })),
      toggleVariant: () =>
        updateShell((previous) => ({
          ...previous,
          layoutVariant: previous.layoutVariant === "longform" ? "traditional" : "longform",
        })),
    },
  };
}

function buildImportBlobPath(fileName: string): string {
  return `incoming/${Date.now()}-${fileName.replace(/[^a-zA-Z0-9._-]+/g, "-")}`;
}

function importDocumentName(file: File): string {
  const relativePath =
    "webkitRelativePath" in file && typeof file.webkitRelativePath === "string"
      ? file.webkitRelativePath
      : "";
  return relativePath.trim().length > 0 ? relativePath : file.name;
}

function saveCurrentProjectWorkspace(
  snapshot: ShellSnapshot,
  projectId: string | null
): ShellSnapshot {
  if (projectId == null) {
    return snapshot;
  }

  return {
    ...snapshot,
    projectTabsByProjectId: {
      ...snapshot.projectTabsByProjectId,
      [projectId]: {
        activeTabId: snapshot.activeTabId,
        openTabs: snapshot.openTabs,
      },
    },
  };
}

function switchProjectWorkspace(snapshot: ShellSnapshot, projectId: string | null): ShellSnapshot {
  const persisted = saveCurrentProjectWorkspace(snapshot, snapshot.selectedProjectId);
  if (projectId == null) {
    return {
      ...persisted,
      activeTabId: null,
      openTabs: [],
      selectedProjectId: null,
    };
  }

  const workspace: ProjectWorkspaceSnapshot = persisted.projectTabsByProjectId[projectId] ?? {
    activeTabId: null,
    openTabs: [],
  };

  return {
    ...persisted,
    activeTabId: workspace.activeTabId,
    openTabs: workspace.openTabs,
    selectedProjectId: projectId,
  };
}

function matchesFilter(value: string, filter: string): boolean {
  const trimmed = filter.trim();
  if (trimmed.length === 0) {
    return true;
  }
  return value.toLowerCase().includes(trimmed.toLowerCase());
}

function filterDocumentRows(
  rows: DocumentSegmentSummary[] | undefined,
  filter: string
): DocumentSegmentSummary[] {
  return (rows ?? []).filter((row) => matchesFilter(row.sourceText ?? "", filter));
}

function filterTmRows(
  rows: TranslationUnitSummary[] | undefined,
  filter: string
): TranslationUnitSummary[] {
  return (rows ?? []).filter((row) => matchesFilter(row.sourceSeg ?? "", filter));
}

function normaliseDescriptor(descriptor: {
  authRequirement?: string;
  browserExecutable?: boolean;
  expirationEnforced?: boolean;
  expiresAt?: string | null;
  headers?: Record<string, string>;
  kind?: string;
  method?: string;
  payloadBase64?: string | null;
  responseHeadersToCapture?: string[];
  url?: string;
}): ClientBlobTransferDescriptor {
  if (!descriptor.kind || !descriptor.method || !descriptor.url || !descriptor.authRequirement) {
    throw new Error("Blob transfer descriptor response was missing required fields");
  }

  return {
    authRequirement: descriptor.authRequirement as ClientBlobTransferDescriptor["authRequirement"],
    browserExecutable: descriptor.browserExecutable ?? false,
    expirationEnforced: descriptor.expirationEnforced ?? false,
    expiresAt: descriptor.expiresAt ?? null,
    headers: descriptor.headers ?? {},
    kind: descriptor.kind as ClientBlobTransferDescriptor["kind"],
    method: descriptor.method as ClientBlobTransferDescriptor["method"],
    payloadBase64: descriptor.payloadBase64 ?? null,
    responseHeadersToCapture: descriptor.responseHeadersToCapture ?? [],
    url: descriptor.url,
  };
}
