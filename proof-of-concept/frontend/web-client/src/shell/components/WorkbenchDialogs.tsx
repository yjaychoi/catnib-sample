import { useState } from "react";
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
    stepWorkflowBusy,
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

  if (dialogState?.kind === "create-step") {
    return <CreateTranslationStepDialog controller={controller} pending={stepWorkflowBusy} />;
  }

  if (dialogState?.kind === "export-step") {
    return <ExportTranslationStepDialog controller={controller} pending={stepWorkflowBusy} />;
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

function CreateTranslationStepDialog({
  controller,
  pending,
}: {
  controller: WorkbenchController;
  pending: boolean;
}) {
  const dialogState = controller.dialogState;
  const [targetLang, setTargetLang] = useState("");
  const [name, setName] = useState("");
  const [error, setError] = useState<string | null>(null);

  if (dialogState?.kind !== "create-step") {
    return null;
  }

  const modeLabel =
    dialogState.mode === "pivot" ? "New Pivot Translation" : "New Target Language Translation";

  async function handleSubmit() {
    setError(null);
    try {
      await controller.actions.handleCreateStepSubmit({
        name,
        targetLang,
      });
    } catch (nextError) {
      setError(
        nextError instanceof Error ? nextError.message : "Unable to create translation step"
      );
    }
  }

  return (
    <ModalDialog
      actions={
        <>
          <button
            className="dialog-button dialog-button--ghost"
            onClick={() => controller.actions.setDialogState(null)}
            type="button"
          >
            Cancel
          </button>
          <button
            className="dialog-button dialog-button--primary"
            disabled={pending || targetLang.trim().length === 0}
            onClick={() => void handleSubmit()}
            type="button"
          >
            {pending ? "Creating..." : "Create Translation"}
          </button>
        </>
      }
      description="Create a new document step from the selected workflow root without leaving the current shell context."
      title={modeLabel}
    >
      <label className="dialog-field">
        <span>Document</span>
        <div className="dialog-static-value">{dialogState.documentName}</div>
      </label>
      <label className="dialog-field">
        <span>Source workflow</span>
        <div className="dialog-static-value">
          {dialogState.workflowLabel ?? `${dialogState.sourceLang} > --`}
        </div>
      </label>
      <label className="dialog-field">
        <span>Target language</span>
        <input
          autoFocus
          onChange={(event) => setTargetLang(event.target.value)}
          placeholder="fr-FR"
          value={targetLang}
        />
      </label>
      <label className="dialog-field">
        <span>Step name (optional)</span>
        <input
          onChange={(event) => setName(event.target.value)}
          placeholder="en-US > fr-FR"
          value={name}
        />
      </label>
      {error ? <p className="dialog-error">{error}</p> : null}
    </ModalDialog>
  );
}

function ExportTranslationStepDialog({
  controller,
  pending,
}: {
  controller: WorkbenchController;
  pending: boolean;
}) {
  const dialogState = controller.dialogState;
  const [exportPath, setExportPath] = useState(
    dialogState?.kind === "export-step" ? dialogState.defaultPath : ""
  );
  const [fileName, setFileName] = useState(
    dialogState?.kind === "export-step" ? dialogState.defaultFileName : ""
  );
  const [selectedStepId, setSelectedStepId] = useState(
    dialogState?.kind === "export-step" ? dialogState.stepId : ""
  );
  const [error, setError] = useState<string | null>(null);

  if (dialogState?.kind !== "export-step") {
    return null;
  }

  async function handleSubmit() {
    setError(null);
    try {
      await controller.actions.handleExportStepSubmit({
        exportPath,
        fileName,
        stepId: selectedStepId,
      });
    } catch (nextError) {
      setError(
        nextError instanceof Error ? nextError.message : "Unable to export translation step"
      );
    }
  }

  const selectedWorkflow =
    dialogState.workflowOptions.find((option) => option.stepId === selectedStepId) ??
    dialogState.workflowOptions[0];

  return (
    <ModalDialog
      actions={
        <>
          <button
            className="dialog-button dialog-button--ghost"
            onClick={() => controller.actions.setDialogState(null)}
            type="button"
          >
            Cancel
          </button>
          <button
            className="dialog-button dialog-button--primary"
            disabled={pending}
            onClick={() => void handleSubmit()}
            type="button"
          >
            {pending ? "Preparing..." : "Download Export"}
          </button>
        </>
      }
      description="Generate an export artifact for the selected handed-off step and download it through Catnib's descriptor-based transfer path."
      title="Export Translation Step"
    >
      <label className="dialog-field">
        <span>Document</span>
        <div className="dialog-static-value">{dialogState.documentName}</div>
      </label>
      <label className="dialog-field">
        <span>Language</span>
        <select onChange={(event) => setSelectedStepId(event.target.value)} value={selectedStepId}>
          {dialogState.workflowOptions.map((option) => (
            <option key={option.stepId} value={option.stepId}>
              {option.workflowLabel}
            </option>
          ))}
        </select>
      </label>
      <label className="dialog-field">
        <span>Export path</span>
        <input
          onChange={(event) => setExportPath(event.target.value)}
          placeholder="exports"
          value={exportPath}
        />
      </label>
      <label className="dialog-field">
        <span>Selected workflow</span>
        <div className="dialog-static-value">
          {selectedWorkflow?.workflowLabel ?? dialogState.workflowLabel}
        </div>
      </label>
      <label className="dialog-field">
        <span>File name</span>
        <input
          autoFocus
          onChange={(event) => setFileName(event.target.value)}
          placeholder={dialogState.defaultFileName}
          value={fileName}
        />
      </label>
      {error ? <p className="dialog-error">{error}</p> : null}
    </ModalDialog>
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
