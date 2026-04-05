import { useEffect, useRef, useState } from "react";
import { DocumentPane } from "../../features/documents/components/DocumentPane";
import { ExplorerView } from "../../features/projects/components/ExplorerView";
import { StringsListView } from "../../features/strings-list/components/StringsListView";
import { TmManagementView } from "../../features/tm/components/TmManagementView";
import { TmPane } from "../../features/tm/components/TmPane";
import { Icon, type IconName } from "../../shared/components/Icon";
import { Logo } from "../../shared/components/Logo";
import { MetadataPane } from "../../shared/components/MetadataPane";
import { ModalDialog } from "../../shared/components/ModalDialog";
import { ScrollContainer } from "../../shared/components/ScrollContainer";
import { fileVisualForName, tmFileVisual } from "../../shared/fileVisual";
import type { WorkbenchController } from "../../app/useWorkbenchController";

type ActivityButtonProps = {
  active?: boolean;
  icon: IconName;
  label: string;
  onClick: () => void;
};

export function WorkbenchShell({ controller }: { controller: WorkbenchController }) {
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const folderInputRef = useRef<HTMLInputElement | null>(null);
  const tabStripRef = useRef<HTMLDivElement | null>(null);
  const [tabStripIndicators, setTabStripIndicators] = useState({
    canScrollLeft: false,
    canScrollRight: false,
  });

  const {
    activeDocumentBootstrap,
    activeDocumentError,
    activeDocumentLoading,
    activeTab,
    activeTmSummary,
    activeTmUnits,
    activeTmUnitsLoading,
    bottomViewId,
    bottomViews,
    createProjectPending,
    currentProject,
    dialogState,
    explorerFilter,
    importError,
    importFiles,
    importPending,
    importSourceLang,
    importTargetLang,
    isDesktopMode,
    pendingProjectName,
    projects,
    selectedDocumentSegment,
    selectedProjectId,
    selectedTmUnit,
    selection,
    shell,
    stringsFilter,
    stringsRows,
    visibleDocumentRows,
    visibleExplorerDocuments,
    visibleTmRows,
    visibleTms,
    actions,
  } = controller;

  const activeDocumentId = activeTab?.kind === "document" ? activeTab.documentId : null;
  const importSummary =
    importFiles.length === 0
      ? "No source package selected"
      : importFiles.length === 1
        ? importDocumentName(importFiles[0])
        : `${importFiles.length} files selected`;

  useEffect(() => {
    const element = tabStripRef.current;
    if (!element) {
      return;
    }

    const updateIndicators = () => {
      const maxScrollLeft = element.scrollWidth - element.clientWidth;
      setTabStripIndicators({
        canScrollLeft: element.scrollLeft > 2,
        canScrollRight: maxScrollLeft - element.scrollLeft > 2,
      });
    };

    updateIndicators();
    element.addEventListener("scroll", updateIndicators, { passive: true });
    const resizeObserver =
      typeof ResizeObserver === "undefined" ? null : new ResizeObserver(() => updateIndicators());
    resizeObserver?.observe(element);
    window.addEventListener("resize", updateIndicators);

    return () => {
      element.removeEventListener("scroll", updateIndicators);
      resizeObserver?.disconnect();
      window.removeEventListener("resize", updateIndicators);
    };
  }, [shell.activeTabId, shell.openTabs]);

  return (
    <div className="workbench-root">
      <aside className="activity-bar">
        <div className="activity-bar__logo" aria-label="Catnib">
          <Logo className="logo-image" />
        </div>
        <div className="activity-bar__section" data-component="activity-buttons">
          <ActivityButton
            active={shell.selectedActivity === "explorer" && shell.left.visible}
            icon="folder_open"
            label="Explorer"
            onClick={() => actions.toggleLeftActivity("explorer")}
          />
          <ActivityButton
            active={shell.selectedActivity === "strings" && shell.left.visible}
            icon="translate"
            label="Strings List"
            onClick={() => actions.toggleLeftActivity("strings")}
          />
          <ActivityButton
            active={shell.selectedActivity === "tm" && shell.left.visible}
            icon="library_books"
            label="TM Management"
            onClick={() => actions.toggleLeftActivity("tm")}
          />
        </div>
        <div className="activity-bar__spacer" />
        <div className="activity-bar__section">
          <ActivityButton
            active={false}
            icon="account_circle"
            label="Account"
            onClick={() => undefined}
          />
          <ActivityButton
            active={false}
            icon="settings"
            label="Settings"
            onClick={() => undefined}
          />
        </div>
      </aside>

      <div className="workbench-shell">
        <header className="workbench-header">
          <div className="header-left">
            <button
              className="project-name project-name--button"
              onClick={() => actions.setDialogState({ kind: "switch-project" })}
              type="button"
            >
              {currentProject?.name ?? "Current Project Name"}
            </button>
            <nav className="menu-bar" aria-label="Workbench menu">
              {["File", "Edit", "Selection", "View", "Go", "Run", "Terminal", "Help"].map(
                (label) => (
                  <button className="menu-button" key={label} type="button">
                    {label}
                  </button>
                )
              )}
            </nav>
          </div>
          <div className="header-actions">
            <button className="icon-button" type="button">
              <Icon className="icon-lg" name="search" />
            </button>
            <div className="divider-v" />
            <button className="icon-button" onClick={actions.toggleVariant} type="button">
              <Icon className="icon-lg" name="vertical_split" />
            </button>
            <div className="divider-v" />
            <button
              className="icon-button"
              onClick={() => actions.togglePane("left")}
              type="button"
            >
              <Icon className="icon-lg" name="left_panel_open" />
            </button>
            <button
              className="icon-button"
              onClick={() => actions.togglePane("bottom")}
              type="button"
            >
              <Icon className="icon-lg" name="bottom_panel_open" />
            </button>
            <button
              className="icon-button"
              onClick={() => actions.togglePane("right")}
              type="button"
            >
              <Icon className="icon-lg" name="right_panel_open" />
            </button>
            <div className="divider-v" />
            <button className="icon-button" onClick={actions.toggleTheme} type="button">
              <Icon
                className="icon-lg"
                name={shell.theme === "dark" ? "light_mode" : "dark_mode"}
              />
            </button>
          </div>
        </header>

        <div className="workbench-body">
          {shell.left.visible ? (
            <aside className="left-pane" style={{ width: shell.left.size }}>
              <div className="sidebar-header">
                <span>{leftPaneTitle(shell.selectedActivity)}</span>
                <div className="icon-group-tight">
                  {shell.selectedActivity === "explorer" ? (
                    <>
                      {currentProject ? (
                        <button
                          className="icon-btn"
                          onClick={() => {
                            actions.setImportError(null);
                            actions.setDialogState({ kind: "import-document" });
                          }}
                          type="button"
                        >
                          <Icon className="icon-sm" name="upload_file" />
                        </button>
                      ) : null}
                      <button className="icon-btn" type="button">
                        <Icon className="icon-sm" name="more_horiz" />
                      </button>
                    </>
                  ) : shell.selectedActivity === "tm" ? (
                    <>
                      <button className="icon-btn" type="button">
                        <Icon className="icon-sm" name="add" />
                      </button>
                      <button className="icon-btn" type="button">
                        <Icon className="icon-sm" name="more_horiz" />
                      </button>
                    </>
                  ) : (
                    <button className="icon-btn" type="button">
                      <Icon className="icon-sm" name="more_horiz" />
                    </button>
                  )}
                </div>
              </div>
              <div className="left-pane__body scroll-host">
                <label className="pane-filter">
                  <Icon className="pane-filter__icon icon-sm" name="filter_list" />
                  <input
                    onChange={(event) => {
                      if (shell.selectedActivity === "strings") {
                        actions.setStringsFilter(event.target.value);
                        return;
                      }
                      actions.setExplorerFilter(event.target.value);
                    }}
                    placeholder={
                      shell.selectedActivity === "strings"
                        ? "Filter strings..."
                        : shell.selectedActivity === "tm"
                          ? "Filter TMs..."
                          : "Filter files..."
                    }
                    value={shell.selectedActivity === "strings" ? stringsFilter : explorerFilter}
                  />
                </label>

                {shell.selectedActivity === "explorer" ? (
                  <ExplorerView
                    activeDocumentId={activeDocumentId}
                    currentProject={currentProject}
                    documents={visibleExplorerDocuments}
                    onOpenDocument={actions.openDocumentTab}
                    onOpenProjectDialog={() => actions.setDialogState({ kind: "switch-project" })}
                  />
                ) : shell.selectedActivity === "strings" ? (
                  <StringsListView
                    activeTab={activeTab}
                    onSelectRow={(row) => actions.setSelection({ id: row.id, kind: row.kind })}
                    rows={stringsRows}
                    selectedRowId={selection?.id ?? null}
                  />
                ) : (
                  <TmManagementView
                    currentTmId={activeTab?.kind === "tm" ? activeTab.tmId : null}
                    onOpenTm={actions.openTmTab}
                    tms={visibleTms}
                  />
                )}
              </div>
              <div
                className="resize-handle resize-handle--right"
                onMouseDown={(event) => actions.beginResize("left", event)}
              />
            </aside>
          ) : null}

          <main className="center-shell">
            <div
              className={`editor-tabs-shell ${
                tabStripIndicators.canScrollLeft ? "editor-tabs-shell--can-scroll-left" : ""
              } ${tabStripIndicators.canScrollRight ? "editor-tabs-shell--can-scroll-right" : ""}`}
            >
              <div className="editor-tabs" ref={tabStripRef}>
                {shell.openTabs.length === 0 ? (
                  <div className="editor-tabs__empty">No open tabs</div>
                ) : (
                  shell.openTabs.flatMap((tab, index) => {
                    const visual =
                      tab.kind === "document" ? fileVisualForName(tab.title) : tmFileVisual();
                    const isActive = tab.id === shell.activeTabId;
                    return [
                      <button
                        className={`editor-tab ${isActive ? "editor-tab--active active" : ""}`}
                        key={tab.id}
                        onClick={() => actions.setActiveTabId(tab.id)}
                        type="button"
                      >
                        <Icon
                          className={`icon-md editor-tab__icon ${visual.toneClass}`}
                          name={visual.icon}
                        />
                        <span className="editor-tab__label">{leafName(tab.title)}</span>
                        <span
                          className="editor-tab__close"
                          onClick={(event) => {
                            event.stopPropagation();
                            actions.closeTab(tab.id);
                          }}
                        >
                          <Icon className="icon-sm" name="close" />
                        </span>
                      </button>,
                      index < shell.openTabs.length - 1 ? (
                        <div className="tab-divider" key={`${tab.id}:divider`} />
                      ) : null,
                    ];
                  })
                )}
              </div>
            </div>

            <div className="toolbar-strip">
              <div className="breadcrumbs">
                {buildBreadcrumbs(currentProject?.name ?? "projects", activeTab?.title ?? null).map(
                  (crumb, index) => (
                    <span className="breadcrumbs__segment" key={`${crumb}-${index}`}>
                      {index > 0 ? (
                        <Icon className="breadcrumbs__icon icon-sm" name="chevron_right" />
                      ) : null}
                      <span>{crumb}</span>
                    </span>
                  )
                )}
              </div>
              <div className="toolbar-actions">
                <button className="toolbar-btn" type="button">
                  <Icon className="icon-sm" name="filter_list" />
                  <span>Filter rows</span>
                </button>
                <div className="divider-v" />
                <button className="toolbar-btn" type="button">
                  <Icon className="icon-sm" name="sort" />
                  <span>Sort by ID</span>
                </button>
                <div className="divider-v" />
                <button className="toolbar-btn" type="button">
                  <Icon className="icon-sm" name="search" />
                  <span>Search</span>
                </button>
              </div>
            </div>

            <div className="center-canvas">
              {activeTab == null ? (
                <EmptyWorkbenchState />
              ) : activeTab.kind === "document" ? (
                <DocumentPane
                  bootstrap={activeDocumentBootstrap}
                  error={activeDocumentError}
                  isLoading={activeDocumentLoading}
                  layoutVariant={shell.layoutVariant}
                  onSelectRow={(row) =>
                    actions.setSelection({ id: row.segmentId!, kind: "document" })
                  }
                  selectedRowId={selection?.kind === "document" ? selection.id : null}
                />
              ) : (
                <TmPane
                  isLoading={activeTmUnitsLoading}
                  layoutVariant={shell.layoutVariant}
                  tm={activeTmSummary}
                  units={activeTmUnits}
                  onSelectRow={(row) => actions.setSelection({ id: row.id!, kind: "tm" })}
                  selectedRowId={selection?.kind === "tm" ? selection.id : null}
                />
              )}
            </div>

            {shell.bottom.visible ? (
              <section className="bottom-panel" style={{ height: shell.bottom.size }}>
                <div className="bottom-panel__header panel-header">
                  <div className="panel-tabs">
                    {bottomViews.map((view) => (
                      <button
                        className={`panel-tab ${bottomViewId === view.id ? "panel-tab--active" : ""}`}
                        data-selected={bottomViewId === view.id ? "true" : undefined}
                        key={view.id}
                        onClick={() => actions.setBottomViewId(view.id)}
                        type="button"
                      >
                        {view.title}
                      </button>
                    ))}
                  </div>
                  <div className="panel-actions">
                    <button className="toolbar-btn" type="button">
                      <Icon className="icon-sm" name="filter_list" />
                      <span>{activeTab?.kind === "tm" ? "TM" : "Project"}</span>
                    </button>
                    <div className="divider-v" />
                    <div className="icon-group-tight">
                      <button className="icon-btn" type="button">
                        <Icon className="icon-sm" name="add" />
                      </button>
                      <button className="icon-btn" type="button">
                        <Icon className="icon-sm" name="more_horiz" />
                      </button>
                      <button
                        className="icon-btn"
                        onClick={() => actions.togglePane("bottom")}
                        type="button"
                      >
                        <Icon className="icon-sm" name="close" />
                      </button>
                    </div>
                  </div>
                </div>
                <ScrollContainer axis="y" className="bottom-panel__content">
                  <div className="scaffold-message">
                    Bottom panel scaffolding is live in OKP4. Comments, preview, and problems land
                    in later OKPs.
                  </div>
                </ScrollContainer>
                <div
                  className="resize-handle resize-handle--top"
                  onMouseDown={(event) => actions.beginResize("bottom", event)}
                />
              </section>
            ) : null}
          </main>

          {shell.right.visible ? (
            <aside className="right-pane" style={{ width: shell.right.size }}>
              <div className="sidebar-header">
                <span>{activeTab?.kind === "tm" ? "Entry Metadata" : "Metadata"}</span>
                <button className="icon-btn" type="button">
                  <Icon className="icon-sm" name="more_horiz" />
                </button>
              </div>
              <MetadataPane
                documentBootstrap={activeDocumentBootstrap}
                selectedDocumentSegment={selectedDocumentSegment}
                selectedTmUnit={selectedTmUnit}
                tm={activeTmSummary}
              />
              <div
                className="resize-handle resize-handle--left"
                onMouseDown={(event) => actions.beginResize("right", event)}
              />
            </aside>
          ) : null}
        </div>

        <footer className="status-bar">
          <div className="status-bar__group">
            <div className="status-pill">
              <Icon className="icon-sm" name="check" />
              <span>Ready</span>
            </div>
            <div className="status-pill">
              <Icon className="icon-sm" name="cloud_done" />
              <span>{isDesktopMode ? "Desktop" : "Live"}</span>
            </div>
            <div className="status-pill">
              <Icon className="icon-xs" name="cancel" />
              <span>0 Errors</span>
            </div>
            <div className="status-pill">
              <Icon className="icon-xs" name="warning" />
              <span>
                {activeTab?.kind === "document"
                  ? `${visibleDocumentRows.length} document rows`
                  : `${visibleTmRows.length} TM rows`}
              </span>
            </div>
          </div>
          <div className="status-bar__group">
            <div className="status-pill">{shell.layoutVariant}</div>
            <div className="status-pill">
              {activeTab?.kind === "document"
                ? `${activeDocumentBootstrap?.document?.sourceLang ?? "--"} -> workflow`
                : `${activeTmSummary?.sourceLang ?? "--"} -> ${activeTmSummary?.targetLangs?.[0] ?? "--"}`}
            </div>
          </div>
        </footer>
      </div>

      {dialogState?.kind === "create-project" ? (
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
      ) : null}

      {dialogState?.kind === "switch-project" ? (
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
      ) : null}

      {dialogState?.kind === "import-document" ? (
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
          <div className="dialog-field">
            <span>Current project</span>
            <div className="dialog-static-value">
              {currentProject?.name ?? "Open a project first"}
            </div>
          </div>
          <label className="dialog-field">
            <span>Source language</span>
            <input
              onChange={(event) => actions.setImportSourceLang(event.target.value)}
              placeholder="ko-KR"
              value={importSourceLang}
            />
          </label>
          <label className="dialog-field">
            <span>Target language hint (optional)</span>
            <input
              onChange={(event) => actions.setImportTargetLang(event.target.value)}
              placeholder="en-US"
              value={importTargetLang}
            />
          </label>
          <div className="dialog-field">
            <span>Source package</span>
            <div className="dialog-file-row">
              <button
                className="dialog-button dialog-button--ghost"
                disabled={selectedProjectId == null}
                onClick={() => fileInputRef.current?.click()}
                type="button"
              >
                Choose File
              </button>
              <button
                className="dialog-button dialog-button--ghost"
                disabled={selectedProjectId == null}
                onClick={() => folderInputRef.current?.click()}
                type="button"
              >
                Choose Folder
              </button>
            </div>
            <span className="dialog-file-name">{importSummary}</span>
            <input
              hidden
              onChange={(event) => {
                actions.setImportFiles(Array.from(event.target.files ?? []));
                actions.setImportError(null);
              }}
              ref={fileInputRef}
              type="file"
            />
            <input
              hidden
              multiple
              onChange={(event) => {
                actions.setImportFiles(Array.from(event.target.files ?? []));
                actions.setImportError(null);
              }}
              ref={folderInputRef}
              // @ts-expect-error webkitdirectory is required for folder-tree selection in Chromium/Electron.
              webkitdirectory=""
              type="file"
            />
          </div>
          {importError ? <p className="dialog-error">{importError}</p> : null}
        </ModalDialog>
      ) : null}
    </div>
  );
}

function ActivityButton({ active = false, icon, label, onClick }: ActivityButtonProps) {
  return (
    <button
      className={`activity-button ${active ? "activity-button--active" : ""}`}
      onClick={onClick}
      type="button"
    >
      <Icon className="icon-xl" name={icon} />
      <span className="activity-button__tooltip">{label}</span>
    </button>
  );
}

function EmptyWorkbenchState() {
  return (
    <div className="empty-workbench">
      <div className="empty-workbench__eyebrow">Shared Editor Shell</div>
      <p>Select a document from the Explorer or a TM from TM Management.</p>
    </div>
  );
}

function leftPaneTitle(activity: WorkbenchController["shell"]["selectedActivity"]): string {
  switch (activity) {
    case "strings":
      return "Strings List";
    case "tm":
      return "TM Management";
    default:
      return "Explorer";
  }
}

function buildBreadcrumbs(projectName: string, activeTitle: string | null): string[] {
  if (!activeTitle) {
    return [projectName];
  }
  return [projectName, ...activeTitle.split("/").filter(Boolean)];
}

function leafName(value: string): string {
  const parts = value.split("/").filter(Boolean);
  return parts[parts.length - 1] ?? value;
}

function importDocumentName(file: File): string {
  const relativePath =
    "webkitRelativePath" in file && typeof file.webkitRelativePath === "string"
      ? file.webkitRelativePath
      : "";
  return relativePath.trim().length > 0 ? relativePath : file.name;
}
