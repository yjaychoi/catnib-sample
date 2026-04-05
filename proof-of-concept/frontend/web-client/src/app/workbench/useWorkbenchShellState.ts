import { useEffect, type MouseEvent as ReactMouseEvent } from "react";
import { useShallow } from "zustand/react/shallow";
import {
  type ActivityId,
  BOTTOM_PANE_MIN_SIZE,
  LEFT_PANE_MIN_SIZE,
} from "../../shell/state/shellTypes";
import {
  type DialogState,
  type PaneSide,
  type RowSelection,
  useWorkbenchStore,
} from "../../shell/state/workbenchStore";

const RIGHT_PANE_MIN_SIZE = 200;

export function useWorkbenchShellState() {
  const state = useWorkbenchStore(
    useShallow((store) => ({
      actions: store.actions,
      bottomViewId: store.bottomViewId,
      dialogState: store.dialogState,
      explorerFilter: store.explorerFilter,
      importError: store.importError,
      importFiles: store.importFiles,
      importSourceLang: store.importSourceLang,
      importTargetLang: store.importTargetLang,
      pendingProjectName: store.pendingProjectName,
      selection: store.selection,
      shell: store.shell,
      stringsFilter: store.stringsFilter,
    }))
  );

  useEffect(() => {
    state.actions.persistShell();
  }, [state.actions, state.shell]);

  useEffect(() => {
    if (typeof document === "undefined") {
      return;
    }
    document.documentElement.classList.toggle("dark", state.shell.theme === "dark");
    document.documentElement.style.colorScheme = state.shell.theme;
  }, [state.shell.theme]);

  return {
    ...state,
    beginResize: (side: PaneSide, event: ReactMouseEvent<HTMLDivElement>) => {
      beginResize(state.actions, state.shell, side, event);
    },
    setDialogState: (dialogState: DialogState) => state.actions.setDialogState(dialogState),
    setSelection: (selection: RowSelection) => state.actions.setSelection(selection),
    setSelectedProjectId: (projectId: string | null) =>
      state.actions.setSelectedProjectId(projectId),
    toggleLeftActivity: (activity: ActivityId) => state.actions.toggleLeftActivity(activity),
    togglePane: (side: PaneSide) => state.actions.togglePane(side),
  };
}

function beginResize(
  actions: Pick<
    ReturnType<typeof useWorkbenchStore.getState>["actions"],
    "setPaneSize" | "setPaneVisibility"
  >,
  shell: ReturnType<typeof useWorkbenchStore.getState>["shell"],
  side: PaneSide,
  event: ReactMouseEvent<HTMLDivElement>
) {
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

    if (proposedSize < min / 2) {
      actions.setPaneVisibility(side, false);
      return;
    }

    actions.setPaneSize(side, Math.max(min, proposedSize));
    actions.setPaneVisibility(side, true);
  }

  function handleMouseUp() {
    document.removeEventListener("mousemove", handleMouseMove);
    document.removeEventListener("mouseup", handleMouseUp);
    document.body.classList.remove("is-resizing");
  }

  document.addEventListener("mousemove", handleMouseMove);
  document.addEventListener("mouseup", handleMouseUp);
}
