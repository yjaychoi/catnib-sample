import {
  BOTTOM_PANE_MIN_SIZE,
  DEFAULT_BOTTOM_PANE_SIZE,
  DEFAULT_LEFT_PANE_SIZE,
  DEFAULT_RIGHT_PANE_SIZE,
  DEFAULT_SHELL_SNAPSHOT,
  LEFT_PANE_MIN_SIZE,
  RIGHT_PANE_MIN_SIZE,
  type ActivityId,
  type LayoutVariant,
  type ProjectWorkspaceSnapshot,
  type ShellSnapshot,
  type ShellTab,
  type ThemeMode,
} from "./shellTypes";

export const SHELL_STORAGE_KEY = "catnib.shell.v1";

type MinimalStorage = Pick<Storage, "getItem" | "setItem">;

function isObject(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null;
}

function asTheme(value: unknown): ThemeMode {
  return value === "light" ? "light" : "dark";
}

function asLayoutVariant(value: unknown): LayoutVariant {
  return value === "traditional" ? "traditional" : "longform";
}

function asActivity(value: unknown): ActivityId {
  return value === "strings" || value === "tm" ? value : "explorer";
}

function asString(value: unknown): string | null {
  return typeof value === "string" && value.length > 0 ? value : null;
}

function asBoolean(value: unknown, fallback: boolean): boolean {
  return typeof value === "boolean" ? value : fallback;
}

function asSize(value: unknown, fallback: number, min: number): number {
  return typeof value === "number" && Number.isFinite(value)
    ? Math.max(min, Math.round(value))
    : fallback;
}

function sanitizeTab(raw: unknown): ShellTab | null {
  if (!isObject(raw) || typeof raw.id !== "string" || typeof raw.title !== "string") {
    return null;
  }

  if (raw.kind === "document") {
    if (typeof raw.projectId !== "string" || typeof raw.documentId !== "string") {
      return null;
    }
    return {
      bottomPanelViews: ["preview", "comments", "problems"],
      documentId: raw.documentId,
      id: raw.id,
      kind: "document",
      projectId: raw.projectId,
      rightPaneKind: "metadata",
      stepId: asString(raw.stepId),
      title: raw.title,
      workflowLabel: asString(raw.workflowLabel),
    };
  }

  if (raw.kind === "tm" && typeof raw.tmId === "string") {
    return {
      bottomPanelViews: ["comments", "metadata"],
      id: raw.id,
      kind: "tm",
      rightPaneKind: "metadata",
      title: raw.title,
      tmId: raw.tmId,
    };
  }

  return null;
}

function sanitizeWorkspace(raw: unknown): ProjectWorkspaceSnapshot | null {
  if (!isObject(raw)) {
    return null;
  }

  const openTabs = Array.isArray(raw.openTabs)
    ? raw.openTabs.map(sanitizeTab).filter((tab): tab is ShellTab => tab !== null)
    : [];
  const activeTabId = asString(raw.activeTabId);
  const hasActiveTab = activeTabId != null && openTabs.some((tab) => tab.id === activeTabId);

  return {
    activeTabId: hasActiveTab ? activeTabId : (openTabs[0]?.id ?? null),
    openTabs,
  };
}

export function sanitizeShellSnapshot(raw: unknown): ShellSnapshot {
  if (!isObject(raw)) {
    return DEFAULT_SHELL_SNAPSHOT;
  }

  const openTabs = Array.isArray(raw.openTabs)
    ? raw.openTabs.map(sanitizeTab).filter((tab): tab is ShellTab => tab !== null)
    : [];
  const activeTabId = asString(raw.activeTabId);
  const hasActiveTab = activeTabId != null && openTabs.some((tab) => tab.id === activeTabId);
  const projectTabsByProjectId = isObject(raw.projectTabsByProjectId)
    ? Object.entries(raw.projectTabsByProjectId).reduce<Record<string, ProjectWorkspaceSnapshot>>(
        (accumulator, [projectId, workspace]) => {
          if (typeof projectId !== "string" || projectId.length === 0) {
            return accumulator;
          }
          const sanitized = sanitizeWorkspace(workspace);
          if (sanitized) {
            accumulator[projectId] = sanitized;
          }
          return accumulator;
        },
        {}
      )
    : {};

  return {
    activeTabId: hasActiveTab ? activeTabId : (openTabs[0]?.id ?? null),
    bottom: {
      size: asSize(
        (raw.bottom as { size?: unknown } | undefined)?.size,
        DEFAULT_BOTTOM_PANE_SIZE,
        BOTTOM_PANE_MIN_SIZE
      ),
      visible: asBoolean((raw.bottom as { visible?: unknown } | undefined)?.visible, true),
    },
    layoutVariant: asLayoutVariant(raw.layoutVariant),
    left: {
      size: asSize(
        (raw.left as { size?: unknown } | undefined)?.size,
        DEFAULT_LEFT_PANE_SIZE,
        LEFT_PANE_MIN_SIZE
      ),
      visible: asBoolean((raw.left as { visible?: unknown } | undefined)?.visible, true),
    },
    openTabs,
    projectTabsByProjectId,
    right: {
      size: asSize(
        (raw.right as { size?: unknown } | undefined)?.size,
        DEFAULT_RIGHT_PANE_SIZE,
        RIGHT_PANE_MIN_SIZE
      ),
      visible: asBoolean((raw.right as { visible?: unknown } | undefined)?.visible, true),
    },
    selectedActivity: asActivity(raw.selectedActivity),
    selectedProjectId: asString(raw.selectedProjectId),
    theme: asTheme(raw.theme),
  };
}

export function loadShellSnapshot(storage?: MinimalStorage): ShellSnapshot {
  if (!storage) {
    return DEFAULT_SHELL_SNAPSHOT;
  }

  try {
    const raw = storage.getItem(SHELL_STORAGE_KEY);
    if (!raw) {
      return DEFAULT_SHELL_SNAPSHOT;
    }
    return sanitizeShellSnapshot(JSON.parse(raw));
  } catch {
    return DEFAULT_SHELL_SNAPSHOT;
  }
}

export function saveShellSnapshot(snapshot: ShellSnapshot, storage?: MinimalStorage): void {
  if (!storage) {
    return;
  }

  try {
    storage.setItem(SHELL_STORAGE_KEY, JSON.stringify(snapshot));
  } catch {
    // Ignore storage failures in the shell.
  }
}
