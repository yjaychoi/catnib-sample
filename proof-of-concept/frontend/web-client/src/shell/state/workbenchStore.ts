import { create } from "zustand";
import { loadShellSnapshot, saveShellSnapshot } from "./shellPersistence";
import {
  createDocumentTab,
  createTmTab,
  type ActivityId,
  type PanelViewId,
  type ProjectWorkspaceSnapshot,
  type ShellSnapshot,
} from "./shellTypes";

export type DialogState =
  | { kind: "create-project" }
  | {
      documentId: string;
      documentName: string;
      kind: "create-step";
      mode: "pivot" | "target";
      projectId: string;
      sourceBranchId: string;
      sourceLang: string;
      stepId: string | null;
      workflowLabel: string | null;
    }
  | {
      defaultFileName: string;
      defaultPath: string;
      documentId: string;
      documentName: string;
      kind: "export-step";
      projectId: string;
      stepId: string;
      workflowLabel: string;
      workflowOptions: Array<{ stepId: string; workflowLabel: string }>;
    }
  | { kind: "switch-project" }
  | { kind: "import-document" }
  | null;

export type RowSelection = { id: string; kind: "document" } | { id: string; kind: "tm" } | null;

export type PaneSide = "left" | "right" | "bottom";

type WorkbenchStoreState = {
  bottomViewId: PanelViewId;
  dialogState: DialogState;
  explorerFilter: string;
  importError: string | null;
  importFiles: File[];
  importSourceLang: string;
  importTargetLang: string;
  pendingProjectName: string;
  selection: RowSelection;
  shell: ShellSnapshot;
  stringsFilter: string;
  actions: {
    closeTab: (tabId: string) => void;
    openDocumentTab: (
      projectId: string,
      documentId: string,
      title: string,
      options?: {
        stepId?: string | null;
        workflowLabel?: string | null;
      }
    ) => void;
    openTmTab: (tmId: string, title: string) => void;
    persistShell: () => void;
    setActiveTabId: (tabId: string | null) => void;
    setBottomViewId: (viewId: PanelViewId) => void;
    setDialogState: (state: DialogState) => void;
    setExplorerFilter: (value: string) => void;
    setImportError: (value: string | null) => void;
    setImportFiles: (files: File[]) => void;
    setImportSourceLang: (value: string) => void;
    setImportTargetLang: (value: string) => void;
    setPaneSize: (side: PaneSide, size: number) => void;
    setPaneVisibility: (side: PaneSide, visible: boolean) => void;
    setPendingProjectName: (value: string) => void;
    setSelectedProjectId: (projectId: string | null) => void;
    setSelection: (selection: RowSelection) => void;
    setShell: (snapshot: ShellSnapshot) => void;
    setStringsFilter: (value: string) => void;
    toggleLeftActivity: (activity: ActivityId) => void;
    togglePane: (side: PaneSide) => void;
    toggleTheme: () => void;
    toggleVariant: () => void;
  };
};

const STORAGE =
  typeof window === "undefined" || typeof window.localStorage === "undefined"
    ? undefined
    : window.localStorage;

function loadInitialShellSnapshot(): ShellSnapshot {
  return loadShellSnapshot(STORAGE);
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

export const useWorkbenchStore = create<WorkbenchStoreState>()((set, get) => ({
  bottomViewId: "comments",
  dialogState: null,
  explorerFilter: "",
  importError: null,
  importFiles: [],
  importSourceLang: "ko-KR",
  importTargetLang: "",
  pendingProjectName: "",
  selection: null,
  shell: loadInitialShellSnapshot(),
  stringsFilter: "",
  actions: {
    closeTab: (tabId) =>
      set((state) => {
        const index = state.shell.openTabs.findIndex((tab) => tab.id === tabId);
        if (index < 0) {
          return state;
        }

        const openTabs = state.shell.openTabs.filter((tab) => tab.id !== tabId);
        const activeTabId =
          state.shell.activeTabId === tabId
            ? (openTabs[index]?.id ?? openTabs[index - 1]?.id ?? null)
            : state.shell.activeTabId;

        return {
          shell: saveCurrentProjectWorkspace(
            { ...state.shell, activeTabId, openTabs },
            state.shell.selectedProjectId
          ),
        };
      }),
    openDocumentTab: (projectId, documentId, title, options) =>
      set((state) => {
        const nextTab = createDocumentTab(projectId, documentId, title, options);
        const existingIndex = state.shell.openTabs.findIndex((tab) => tab.id === nextTab.id);
        const openTabs =
          existingIndex < 0
            ? [...state.shell.openTabs, nextTab]
            : state.shell.openTabs.map((tab, index) => (index === existingIndex ? nextTab : tab));

        return {
          shell: saveCurrentProjectWorkspace(
            {
              ...state.shell,
              activeTabId: nextTab.id,
              openTabs,
              selectedActivity: "explorer",
            },
            projectId
          ),
        };
      }),
    openTmTab: (tmId, title) =>
      set((state) => {
        const nextTab = createTmTab(tmId, title);
        const existing = state.shell.openTabs.find((tab) => tab.id === nextTab.id);
        const openTabs = existing ? state.shell.openTabs : [...state.shell.openTabs, nextTab];

        return {
          shell: saveCurrentProjectWorkspace(
            {
              ...state.shell,
              activeTabId: nextTab.id,
              openTabs,
              selectedActivity: "tm",
            },
            state.shell.selectedProjectId
          ),
        };
      }),
    persistShell: () => {
      saveShellSnapshot(get().shell, STORAGE);
    },
    setActiveTabId: (tabId) =>
      set((state) => ({
        shell: saveCurrentProjectWorkspace(
          { ...state.shell, activeTabId: tabId },
          state.shell.selectedProjectId
        ),
      })),
    setBottomViewId: (viewId) => set({ bottomViewId: viewId }),
    setDialogState: (dialogState) => set({ dialogState }),
    setExplorerFilter: (explorerFilter) => set({ explorerFilter }),
    setImportError: (importError) => set({ importError }),
    setImportFiles: (importFiles) => set({ importFiles }),
    setImportSourceLang: (importSourceLang) => set({ importSourceLang }),
    setImportTargetLang: (importTargetLang) => set({ importTargetLang }),
    setPaneSize: (side, size) =>
      set((state) => ({
        shell: {
          ...state.shell,
          [side]: {
            ...state.shell[side],
            size,
          },
        },
      })),
    setPaneVisibility: (side, visible) =>
      set((state) => ({
        shell: {
          ...state.shell,
          [side]: {
            ...state.shell[side],
            visible,
          },
        },
      })),
    setPendingProjectName: (pendingProjectName) => set({ pendingProjectName }),
    setSelectedProjectId: (projectId) =>
      set((state) => ({
        shell: switchProjectWorkspace(state.shell, projectId),
      })),
    setSelection: (selection) =>
      set((state) => (sameSelection(state.selection, selection) ? state : { selection })),
    setShell: (shell) => set({ shell }),
    setStringsFilter: (stringsFilter) => set({ stringsFilter }),
    toggleLeftActivity: (activity) =>
      set((state) => ({
        shell:
          state.shell.selectedActivity === activity
            ? {
                ...state.shell,
                left: { ...state.shell.left, visible: !state.shell.left.visible },
              }
            : {
                ...state.shell,
                left: { ...state.shell.left, visible: true },
                selectedActivity: activity,
              },
      })),
    togglePane: (side) =>
      set((state) => ({
        shell: {
          ...state.shell,
          [side]: {
            ...state.shell[side],
            visible: !state.shell[side].visible,
          },
        },
      })),
    toggleTheme: () =>
      set((state) => ({
        shell: {
          ...state.shell,
          theme: state.shell.theme === "dark" ? "light" : "dark",
        },
      })),
    toggleVariant: () =>
      set((state) => ({
        shell: {
          ...state.shell,
          layoutVariant: state.shell.layoutVariant === "longform" ? "traditional" : "longform",
        },
      })),
  },
}));

function sameSelection(left: RowSelection, right: RowSelection): boolean {
  if (left === right) {
    return true;
  }
  if (left == null || right == null) {
    return left == null && right == null;
  }
  return left.kind === right.kind && left.id === right.id;
}
