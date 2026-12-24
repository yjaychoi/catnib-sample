export type ThemeMode = "dark" | "light";
export type LayoutVariant = "longform" | "traditional";
export type ActivityId = "explorer" | "strings" | "tm";
export type CenterPaneKind = "document" | "tm";
export type PanelPlacement = "left" | "right" | "bottom";
export type PanelTabCategory = "context-adaptive" | "context-gated" | "global";
export type PanelViewId = ActivityId | "metadata" | "preview" | "comments" | "problems";

export interface PanePreferences {
  size: number;
  visible: boolean;
}

export interface DocumentShellTab {
  bottomPanelViews: PanelViewId[];
  documentId: string;
  id: string;
  kind: "document";
  projectId: string;
  rightPaneKind: "metadata";
  stepId: string | null;
  title: string;
  workflowLabel: string | null;
}

export interface TmShellTab {
  bottomPanelViews: PanelViewId[];
  id: string;
  kind: "tm";
  rightPaneKind: "metadata";
  title: string;
  tmId: string;
}

export type ShellTab = DocumentShellTab | TmShellTab;

export interface ShellSnapshot {
  activeTabId: string | null;
  bottom: PanePreferences;
  layoutVariant: LayoutVariant;
  left: PanePreferences;
  openTabs: ShellTab[];
  projectTabsByProjectId: Record<string, ProjectWorkspaceSnapshot>;
  right: PanePreferences;
  selectedActivity: ActivityId;
  selectedProjectId: string | null;
  theme: ThemeMode;
}

export interface ProjectWorkspaceSnapshot {
  activeTabId: string | null;
  openTabs: ShellTab[];
}

export interface PanelViewDescriptor {
  category: PanelTabCategory;
  id: PanelViewId;
  supportedKinds: CenterPaneKind[] | null;
  title: string;
}

export const DEFAULT_LEFT_PANE_SIZE = 224;
export const DEFAULT_RIGHT_PANE_SIZE = 256;
export const DEFAULT_BOTTOM_PANE_SIZE = 192;
export const LEFT_PANE_MIN_SIZE = 150;
export const RIGHT_PANE_MIN_SIZE = 200;
export const BOTTOM_PANE_MIN_SIZE = 100;

export const PANEL_VIEW_DESCRIPTORS: Record<PanelViewId, PanelViewDescriptor> = {
  comments: {
    category: "context-adaptive",
    id: "comments",
    supportedKinds: null,
    title: "Comments",
  },
  explorer: {
    category: "global",
    id: "explorer",
    supportedKinds: null,
    title: "Explorer",
  },
  metadata: {
    category: "context-adaptive",
    id: "metadata",
    supportedKinds: null,
    title: "Metadata",
  },
  preview: {
    category: "context-gated",
    id: "preview",
    supportedKinds: ["document"],
    title: "Preview",
  },
  problems: {
    category: "context-gated",
    id: "problems",
    supportedKinds: ["document"],
    title: "Problems",
  },
  strings: {
    category: "context-adaptive",
    id: "strings",
    supportedKinds: null,
    title: "Strings List",
  },
  tm: {
    category: "global",
    id: "tm",
    supportedKinds: null,
    title: "TM Management",
  },
};

export const LEFT_PANE_VIEWS: PanelViewId[] = ["explorer", "strings", "tm"];
export const RIGHT_PANE_VIEWS: PanelViewId[] = ["metadata"];
export const BOTTOM_PANE_VIEWS: PanelViewId[] = ["preview", "comments", "problems", "metadata"];

export const DEFAULT_SHELL_SNAPSHOT: ShellSnapshot = {
  activeTabId: null,
  bottom: { size: DEFAULT_BOTTOM_PANE_SIZE, visible: true },
  layoutVariant: "longform",
  left: { size: DEFAULT_LEFT_PANE_SIZE, visible: true },
  openTabs: [],
  projectTabsByProjectId: {},
  right: { size: DEFAULT_RIGHT_PANE_SIZE, visible: true },
  selectedActivity: "explorer",
  selectedProjectId: null,
  theme: "dark",
};

export function getAvailablePanelViews(
  placement: PanelPlacement,
  kind: CenterPaneKind | null,
  supportedBottomViews: PanelViewId[] = []
): PanelViewDescriptor[] {
  const ids =
    placement === "left"
      ? LEFT_PANE_VIEWS
      : placement === "right"
        ? RIGHT_PANE_VIEWS
        : supportedBottomViews;

  return ids
    .map((id) => PANEL_VIEW_DESCRIPTORS[id])
    .filter((descriptor) => {
      if (descriptor.supportedKinds == null || kind == null) {
        return descriptor.supportedKinds == null || kind != null;
      }
      return descriptor.supportedKinds.includes(kind);
    });
}

export function createDocumentTab(
  projectId: string,
  documentId: string,
  title: string,
  options?: {
    stepId?: string | null;
    workflowLabel?: string | null;
  }
): DocumentShellTab {
  const stepId = options?.stepId ?? null;
  return {
    bottomPanelViews: ["preview", "comments", "problems"],
    documentId,
    id: `document:${projectId}:${documentId}:${stepId ?? "source"}`,
    kind: "document",
    projectId,
    rightPaneKind: "metadata",
    stepId,
    title,
    workflowLabel: options?.workflowLabel ?? null,
  };
}

export function createTmTab(tmId: string, title: string): TmShellTab {
  return {
    bottomPanelViews: ["comments", "metadata"],
    id: `tm:${tmId}`,
    kind: "tm",
    rightPaneKind: "metadata",
    title,
    tmId,
  };
}
