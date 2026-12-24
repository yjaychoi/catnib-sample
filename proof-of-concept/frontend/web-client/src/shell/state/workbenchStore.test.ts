import { beforeEach, describe, expect, it, vi } from "vitest";
import { DEFAULT_SHELL_SNAPSHOT } from "./shellTypes";
import { useWorkbenchStore } from "./workbenchStore";

function resetStore() {
  useWorkbenchStore.setState((state) => ({
    ...state,
    bottomViewId: "comments",
    dialogState: null,
    explorerFilter: "",
    importError: null,
    importFiles: [],
    importSourceLang: "ko-KR",
    importTargetLang: "",
    pendingProjectName: "",
    selection: null,
    shell: {
      ...DEFAULT_SHELL_SNAPSHOT,
      projectTabsByProjectId: {},
    },
    stringsFilter: "",
  }));
}

describe("workbench store", () => {
  beforeEach(() => {
    resetStore();
  });

  it("preserves project-scoped tab workspaces when switching projects", () => {
    const { actions } = useWorkbenchStore.getState();

    actions.setSelectedProjectId("project-a");
    actions.openDocumentTab("project-a", "document-1", "Manual One", {
      stepId: "step-1",
      workflowLabel: "ko-KR > en-US",
    });
    actions.openTmTab("tm-1", "TM One");

    actions.setSelectedProjectId("project-b");
    actions.openDocumentTab("project-b", "document-2", "Manual Two", {
      stepId: "step-2",
      workflowLabel: "ko-KR > fr-FR",
    });

    actions.setSelectedProjectId("project-a");

    const { shell } = useWorkbenchStore.getState();

    expect(shell.selectedProjectId).toBe("project-a");
    expect(shell.openTabs.map((tab) => tab.id)).toEqual([
      "document:project-a:document-1:step-1",
      "tm:tm-1",
    ]);
    expect(shell.projectTabsByProjectId["project-b"]?.openTabs.map((tab) => tab.id)).toEqual([
      "document:project-b:document-2:step-2",
    ]);
  });

  it("toggles the selected activity without losing pane visibility semantics", () => {
    const { actions } = useWorkbenchStore.getState();

    actions.toggleLeftActivity("strings");
    expect(useWorkbenchStore.getState().shell.selectedActivity).toBe("strings");
    expect(useWorkbenchStore.getState().shell.left.visible).toBe(true);

    actions.toggleLeftActivity("strings");
    expect(useWorkbenchStore.getState().shell.left.visible).toBe(false);
  });

  it("does not publish a new store state when the same row selection is written twice", () => {
    const { actions } = useWorkbenchStore.getState();
    const listener = vi.fn();
    const unsubscribe = useWorkbenchStore.subscribe(listener);

    try {
      actions.setSelection({ id: "segment-2", kind: "document" });
      expect(listener).toHaveBeenCalledTimes(1);

      actions.setSelection({ id: "segment-2", kind: "document" });
      expect(listener).toHaveBeenCalledTimes(1);
    } finally {
      unsubscribe();
    }
  });
});
