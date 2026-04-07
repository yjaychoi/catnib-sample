import type { WorkbenchController } from "../../app/useWorkbenchController";
import { Icon } from "../../shared/components/Icon";
import { ModalDialog } from "../../shared/components/ModalDialog";

export function WorkbenchDialogs({ controller }: { controller: WorkbenchController }) {
  const {
    createProjectPending,
    currentProject,
    dialogState,
    importError,
    importFiles,
    importPending,
    importSourceLang,
    importTargetLang,
    pendingProjectName,
    projects,
    selectedProjectId,
    actions,
  } = controller;

  if (dialogState?.kind === "create-project") {
    return (
      <ModalDialog
        actions={
          <>
            <button
              className="dialog-button dialog-button--ghost"
              onClick={() => actions.setDialogState(null)}
              type="button"
            >
              Cancel
            </button>
            <button
              className="dialog-button dialog-button--primary"
              disabled={createProjectPending || pendingProjectName.trim().length === 0}
              onClick={() => void actions.handleCreateProjectSubmit()}
              type="button"
            >
              {createProjectPending ? "Creating..." : "Create Project"}
            </button>
          </>
        }
        description="Create a project, then switch into it as a distinct workbench."
        title="Create Project"
      >
        <label className="dialog-field">
          <span>Project name</span>
          <input
            autoFocus
            onChange={(event) => actions.setPendingProjectName(event.target.value)}
            placeholder="Current Project Name"
            value={pendingProjectName}
          />
        </label>
      </ModalDialog>
    );
  }

  if (dialogState?.kind === "switch-project") {
    return (
      <ModalDialog
        actions={
          <>
            <button
              className="dialog-button dialog-button--ghost"
              onClick={() => actions.setDialogState(null)}
              type="button"
            >
              Close
            </button>
            <button
              className="dialog-button dialog-button--primary"
              onClick={() => actions.setDialogState({ kind: "create-project" })}
              type="button"
            >
              Create Project
            </button>
          </>
        }
        description="Switching projects swaps the active document workspace and its open tabs."
        title="Open Project"
      >
        <div className="project-switcher-list">
          {projects.map((project) => (
            <button
              className={`project-switcher-row ${project.id === selectedProjectId ? "project-switcher-row--active" : ""}`}
              key={project.id}
              onClick={() => {
                actions.setSelectedProjectId(project.id ?? null);
                actions.setDialogState(null);
              }}
              type="button"
            >
              <div className="project-switcher-row__title">
                <Icon className="icon-md file-icon--document" name="folder_open" />
                <span>{project.name}</span>
              </div>
              {project.id === selectedProjectId ? (
                <span className="project-switcher-row__meta">Active</span>
              ) : null}
            </button>
          ))}
        </div>
      </ModalDialog>
    );
  }

  if (dialogState?.kind === "import-document") {
    return (
      <ImportDocumentDialog
        controller={controller}
        currentProjectName={currentProject?.name ?? "Open a project first"}
        importError={importError}
        importFiles={importFiles}
        importPending={importPending}
        importSourceLang={importSourceLang}
        importTargetLang={importTargetLang}
        selectedProjectId={selectedProjectId}
      />
    );
  }

  return null;
}

function ImportDocumentDialog({
  controller,
  currentProjectName,
  importError,
  importFiles,
  importPending,
  importSourceLang,
  importTargetLang,
  selectedProjectId,
}: {
  controller: WorkbenchController;
  currentProjectName: string;
  importError: string | null;
  importFiles: File[];
  importPending: boolean;
  importSourceLang: string;
  importTargetLang: string;
  selectedProjectId: string | null;
}) {
  const { actions } = controller;

  return (
    <ModalDialog
      actions={
        <>
          <button
            className="dialog-button dialog-button--ghost"
            onClick={() => {
              actions.setDialogState(null);
              actions.setImportError(null);
            }}
            type="button"
          >
            Cancel
          </button>
          <button
            className="dialog-button dialog-button--primary"
            disabled={
              selectedProjectId == null ||
              importFiles.length === 0 ||
              importSourceLang.trim().length === 0 ||
              importTargetLang.trim().length === 0 ||
              importPending
            }
            onClick={() => void actions.handleImportSubmit()}
            type="button"
          >
            {importPending ? "Importing..." : "Import"}
          </button>
        </>
      }
      description="Choose a single file or a folder tree. Folder selections preserve relative paths in the document explorer."
      title="Import Document"
    >
      <label className="dialog-field">
        <span>Current project</span>
        <div className="dialog-static-value">{currentProjectName}</div>
      </label>
      <label className="dialog-field">
        <span>Source language</span>
        <input
          onChange={(event) => actions.setImportSourceLang(event.target.value)}
          placeholder="ko-KR"
          value={importSourceLang}
        />
      </label>
      <label className="dialog-field">
        <span>Target language</span>
        <input
          onChange={(event) => actions.setImportTargetLang(event.target.value)}
          placeholder="en-US"
          value={importTargetLang}
        />
      </label>
      <ImportFilePicker controller={controller} currentProjectName={currentProjectName} />
      {importError ? <p className="dialog-error">{importError}</p> : null}
    </ModalDialog>
  );
}

function ImportFilePicker({
  controller,
}: {
  controller: WorkbenchController;
  currentProjectName: string;
}) {
  const { actions, importFiles, selectedProjectId } = controller;

  const fileInputId = "import-document-file-input";
  const folderInputId = "import-document-folder-input";

  return (
    <div className="dialog-field">
      <span>Source package</span>
      <div className="dialog-file-row">
        <label className="dialog-button dialog-button--ghost" htmlFor={fileInputId}>
          Choose File
        </label>
        <label className="dialog-button dialog-button--ghost" htmlFor={folderInputId}>
          Choose Folder
        </label>
      </div>
      <span className="dialog-file-name">{summariseImportFiles(importFiles)}</span>
      <input
        disabled={selectedProjectId == null}
        hidden
        id={fileInputId}
        onChange={(event) => {
          actions.setImportFiles(Array.from(event.target.files ?? []));
          actions.setImportError(null);
        }}
        type="file"
      />
      <input
        disabled={selectedProjectId == null}
        hidden
        id={folderInputId}
        multiple
        onChange={(event) => {
          actions.setImportFiles(Array.from(event.target.files ?? []));
          actions.setImportError(null);
        }}
        // @ts-expect-error webkitdirectory is required for folder-tree selection in Chromium/Electron.
        webkitdirectory=""
        type="file"
      />
    </div>
  );
}

function summariseImportFiles(importFiles: File[]): string {
  if (importFiles.length === 0) {
    return "No source package selected";
  }

  return importFiles.length === 1
    ? importDocumentName(importFiles[0])
    : `${importFiles.length} files selected`;
}

function importDocumentName(file: File): string {
  const relativePath =
    "webkitRelativePath" in file && typeof file.webkitRelativePath === "string"
      ? file.webkitRelativePath
      : "";
  return relativePath.trim().length > 0 ? relativePath : file.name;
}
