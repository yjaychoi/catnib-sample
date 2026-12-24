import { useEffect, useMemo, useState } from "react";
import type {
  DocumentSummary,
  DocumentWorkflowRootSummary,
  ProjectSummary,
} from "../../../api/generated";
import { Icon } from "../../../shared/components/Icon";
import { ScrollContainer } from "../../../shared/components/ScrollContainer";
import { fileVisualForName } from "../../../shared/fileVisual";
import { workflowInstanceKey } from "../model/workflowRoots";

type ExplorerTreeNode =
  | {
      children: ExplorerTreeNode[];
      depth: number;
      key: string;
      kind: "folder";
      label: string;
    }
  | {
      children: ExplorerTreeNode[];
      depth: number;
      key: string;
      kind: "workflow-root";
      label: string;
    }
  | {
      depth: number;
      document: DocumentSummary;
      instanceKey: string;
      key: string;
      kind: "document";
      label: string;
      workflowRoot: DocumentWorkflowRootSummary;
    };

type ExplorerContextMenuState = {
  document: DocumentSummary;
  workflowRoot: DocumentWorkflowRootSummary;
  x: number;
  y: number;
};

type ExplorerActionKind = "create-target" | "create-pivot" | "handoff" | "export";

type ExplorerAction = {
  disabled: boolean;
  kind: ExplorerActionKind;
  label: string;
  reason?: string;
};

export function ExplorerView({
  activeDocumentInstanceKey,
  currentProject,
  documents,
  onCreateTranslationStep,
  onExportTranslationStep,
  onHandoffTranslationStep,
  onOpenDocument,
  onOpenProjectDialog,
}: {
  activeDocumentInstanceKey: string | null;
  currentProject: ProjectSummary | null;
  documents: DocumentSummary[];
  onCreateTranslationStep: (
    documentSummary: DocumentSummary,
    workflowRoot: DocumentWorkflowRootSummary,
    mode: "pivot" | "target"
  ) => void;
  onExportTranslationStep: (
    documentSummary: DocumentSummary,
    workflowRoot: DocumentWorkflowRootSummary
  ) => void;
  onHandoffTranslationStep: (
    documentSummary: DocumentSummary,
    workflowRoot: DocumentWorkflowRootSummary
  ) => void;
  onOpenDocument: (
    documentSummary: DocumentSummary,
    workflowRoot: DocumentWorkflowRootSummary
  ) => void;
  onOpenProjectDialog: () => void;
}) {
  const [collapsedFolders, setCollapsedFolders] = useState<Set<string>>(() => new Set());
  const [contextMenu, setContextMenu] = useState<ExplorerContextMenuState | null>(null);

  useEffect(() => {
    if (!contextMenu) {
      return undefined;
    }

    function closeMenu() {
      setContextMenu(null);
    }

    function handleKeyDown(event: KeyboardEvent) {
      if (event.key === "Escape") {
        closeMenu();
      }
    }

    window.addEventListener("keydown", handleKeyDown);
    window.addEventListener("mousedown", closeMenu);
    return () => {
      window.removeEventListener("keydown", handleKeyDown);
      window.removeEventListener("mousedown", closeMenu);
    };
  }, [contextMenu]);

  const tree = useMemo(() => buildExplorerTree(documents), [documents]);

  if (currentProject == null) {
    return (
      <div className="explorer-empty-state">
        <p className="explorer-empty-state__text">No project is currently open.</p>
        <div className="sidebar-project-actions">
          <button className="sidebar-project-btn" onClick={onOpenProjectDialog} type="button">
            <Icon name="folder_open" />
            <span>Open Project</span>
          </button>
        </div>
      </div>
    );
  }

  return (
    <div className="explorer-view">
      <ScrollContainer axis="y" className="explorer-tree">
        {tree.map((node) => (
          <ExplorerNode
            activeDocumentInstanceKey={activeDocumentInstanceKey}
            collapsedFolders={collapsedFolders}
            key={node.key}
            node={node}
            onOpenContextMenu={(nextContextMenu) => setContextMenu(nextContextMenu)}
            onOpenDocument={(documentSummary, workflowRoot) => {
              setContextMenu(null);
              onOpenDocument(documentSummary, workflowRoot);
            }}
            onToggleFolder={(folderKey) => {
              setCollapsedFolders((previous) => {
                const next = new Set(previous);
                if (next.has(folderKey)) {
                  next.delete(folderKey);
                } else {
                  next.add(folderKey);
                }
                return next;
              });
            }}
          />
        ))}
      </ScrollContainer>

      {contextMenu ? (
        <ExplorerDocumentContextMenu
          contextMenu={contextMenu}
          onClose={() => setContextMenu(null)}
          onCreateTranslationStep={onCreateTranslationStep}
          onExportTranslationStep={onExportTranslationStep}
          onHandoffTranslationStep={onHandoffTranslationStep}
        />
      ) : null}
    </div>
  );
}

function ExplorerNode({
  activeDocumentInstanceKey,
  collapsedFolders,
  node,
  onOpenContextMenu,
  onOpenDocument,
  onToggleFolder,
}: {
  activeDocumentInstanceKey: string | null;
  collapsedFolders: Set<string>;
  node: ExplorerTreeNode;
  onOpenContextMenu: (contextMenu: ExplorerContextMenuState) => void;
  onOpenDocument: (
    documentSummary: DocumentSummary,
    workflowRoot: DocumentWorkflowRootSummary
  ) => void;
  onToggleFolder: (folderKey: string) => void;
}) {
  if (node.kind === "document") {
    const visual = fileVisualForName(node.document.name);
    return (
      <button
        className={`explorer-tree-row explorer-tree-row--document ${
          node.instanceKey === activeDocumentInstanceKey ? "sidebar-selected" : "hover-surface"
        }`}
        onClick={() => onOpenDocument(node.document, node.workflowRoot)}
        onContextMenu={(event) => {
          event.preventDefault();
          event.stopPropagation();
          onOpenContextMenu({
            document: node.document,
            workflowRoot: node.workflowRoot,
            x: event.clientX,
            y: event.clientY,
          });
        }}
        style={{ paddingLeft: treeRowPadding(node.depth) }}
        type="button"
      >
        <Icon
          className={`icon-md explorer-tree-row__icon ${visual.toneClass}`}
          name={visual.icon}
        />
        <span className="explorer-tree-row__label">{node.label}</span>
      </button>
    );
  }

  const expanded = !collapsedFolders.has(node.key);
  const isWorkflowRoot = node.kind === "workflow-root";

  return (
    <>
      <button
        aria-expanded={expanded}
        className="explorer-tree-row explorer-tree-row--folder hover-surface"
        onClick={() => onToggleFolder(node.key)}
        style={{ paddingLeft: treeRowPadding(node.depth) }}
        type="button"
      >
        <span className="explorer-tree-row__content">
          <Icon
            className={`icon-md explorer-tree-row__icon ${
              isWorkflowRoot
                ? expanded
                  ? "explorer-tree-row__icon--active"
                  : "explorer-tree-row__icon--inactive"
                : "explorer-tree-row__icon--folder"
            }`}
            name={isWorkflowRoot ? "translate" : expanded ? "folder_open" : "folder"}
          />
          <span className="explorer-tree-row__label">{node.label}</span>
        </span>
        <Icon
          className={`icon-sm explorer-tree-row__trailing ${
            expanded ? "explorer-tree-row__trailing--expanded" : ""
          }`}
          name="chevron_right"
        />
      </button>
      {expanded
        ? node.children.map((child) => (
            <ExplorerNode
              activeDocumentInstanceKey={activeDocumentInstanceKey}
              collapsedFolders={collapsedFolders}
              key={child.key}
              node={child}
              onOpenContextMenu={onOpenContextMenu}
              onOpenDocument={onOpenDocument}
              onToggleFolder={onToggleFolder}
            />
          ))
        : null}
    </>
  );
}

function ExplorerDocumentContextMenu({
  contextMenu,
  onClose,
  onCreateTranslationStep,
  onExportTranslationStep,
  onHandoffTranslationStep,
}: {
  contextMenu: ExplorerContextMenuState;
  onClose: () => void;
  onCreateTranslationStep: (
    documentSummary: DocumentSummary,
    workflowRoot: DocumentWorkflowRootSummary,
    mode: "pivot" | "target"
  ) => void;
  onExportTranslationStep: (
    documentSummary: DocumentSummary,
    workflowRoot: DocumentWorkflowRootSummary
  ) => void;
  onHandoffTranslationStep: (
    documentSummary: DocumentSummary,
    workflowRoot: DocumentWorkflowRootSummary
  ) => void;
}) {
  const actions = buildContextMenuActions(contextMenu.workflowRoot);

  return (
    <div
      className="explorer-context-menu"
      style={{ left: contextMenu.x, top: contextMenu.y }}
      onMouseDown={(event) => event.stopPropagation()}
      role="menu"
    >
      <div className="explorer-context-menu__header">
        <span className="explorer-context-menu__title">
          {contextMenu.document.name?.split("/").filter(Boolean).at(-1) ?? "Document"}
        </span>
        <span className="explorer-context-menu__meta">
          {workflowRootLabel(contextMenu.workflowRoot)}
        </span>
      </div>
      <div className="explorer-context-menu__actions">
        {actions.map((action) => (
          <button
            aria-disabled={action.disabled}
            className={`explorer-context-menu__action ${
              action.disabled ? "explorer-context-menu__action--disabled" : ""
            }`}
            disabled={action.disabled}
            key={action.label}
            title={action.disabled ? action.reason : undefined}
            onClick={() => {
              if (action.disabled) {
                return;
              }
              switch (action.kind) {
                case "create-target":
                  onCreateTranslationStep(contextMenu.document, contextMenu.workflowRoot, "target");
                  break;
                case "create-pivot":
                  onCreateTranslationStep(contextMenu.document, contextMenu.workflowRoot, "pivot");
                  break;
                case "handoff":
                  onHandoffTranslationStep(contextMenu.document, contextMenu.workflowRoot);
                  break;
                case "export":
                  onExportTranslationStep(contextMenu.document, contextMenu.workflowRoot);
                  break;
              }
              onClose();
            }}
            type="button"
          >
            <span>{action.label}</span>
          </button>
        ))}
      </div>
    </div>
  );
}

function buildExplorerTree(documents: DocumentSummary[]): ExplorerTreeNode[] {
  const workflowRoots = new Map<string, Extract<ExplorerTreeNode, { kind: "workflow-root" }>>();

  for (const documentSummary of documents) {
    if (!documentSummary.id) {
      continue;
    }

    const documentRoots =
      documentSummary.workflowRoots && documentSummary.workflowRoots.length > 0
        ? documentSummary.workflowRoots
        : [fallbackWorkflowRoot(documentSummary)];

    for (const workflowRoot of documentRoots) {
      const rootLabel = workflowRootLabel(workflowRoot);
      let rootNode = workflowRoots.get(rootLabel);

      if (!rootNode) {
        rootNode = {
          children: [],
          depth: 1,
          key: `workflow-root:${rootLabel}`,
          kind: "workflow-root",
          label: rootLabel,
        };
        workflowRoots.set(rootLabel, rootNode);
      }

      insertDocumentNode(rootNode, documentSummary, workflowRoot);
    }
  }

  return Array.from(workflowRoots.values())
    .map(sortExplorerNode)
    .sort((left, right) =>
      left.label.localeCompare(right.label, undefined, { sensitivity: "base" })
    );
}

function insertDocumentNode(
  rootNode: Extract<ExplorerTreeNode, { kind: "workflow-root" }>,
  documentSummary: DocumentSummary,
  workflowRoot: DocumentWorkflowRootSummary
) {
  const parts = (documentSummary.name ?? "Untitled document").split("/").filter(Boolean);
  const fileParts = parts.length > 0 ? parts : [documentSummary.name ?? "Untitled document"];
  let current: Extract<ExplorerTreeNode, { kind: "folder" | "workflow-root" }> = rootNode;

  for (let index = 0; index < fileParts.length; index += 1) {
    const part = fileParts[index];
    const isLeaf = index === fileParts.length - 1;

    if (isLeaf) {
      current.children.push({
        depth: current.depth + 1,
        document: documentSummary,
        instanceKey: workflowInstanceKey(documentSummary.id, workflowRoot.stepId),
        key: `document:${rootNode.label}:${documentSummary.id}:${workflowRoot.stepId ?? "source"}`,
        kind: "document",
        label: part,
        workflowRoot,
      });
      continue;
    }

    let folder: Extract<ExplorerTreeNode, { kind: "folder" }> | undefined = current.children.find(
      (child): child is Extract<ExplorerTreeNode, { kind: "folder" }> =>
        child.kind === "folder" && child.label === part
    );

    if (!folder) {
      folder = {
        children: [],
        depth: current.depth + 1,
        key: `folder:${rootNode.label}:${fileParts.slice(0, index + 1).join("/")}`,
        kind: "folder",
        label: part,
      };
      current.children.push(folder);
    }

    current = folder;
  }
}

function sortExplorerNode(node: ExplorerTreeNode): ExplorerTreeNode {
  if (node.kind === "document") {
    return node;
  }

  return {
    ...node,
    children: node.children.map(sortExplorerNode).sort((left, right) => {
      if (left.kind !== right.kind) {
        return left.kind === "document" ? 1 : -1;
      }
      return left.label.localeCompare(right.label, undefined, { sensitivity: "base" });
    }),
  };
}

function treeRowPadding(depth: number): string {
  const basePadding = 12;
  const nestedDepth = Math.max(0, depth - 1);
  return `${basePadding + nestedDepth * 14}px`;
}

function workflowRootLabel(workflowRoot: DocumentWorkflowRootSummary): string {
  return `${workflowRoot.sourceLang ?? "--"} > ${workflowRoot.targetLang ?? "--"}`;
}

function fallbackWorkflowRoot(documentSummary: DocumentSummary): DocumentWorkflowRootSummary {
  return {
    handoffComplete: false,
    sourceLang: documentSummary.sourceLang ?? "--",
    status: "ACTIVE",
    targetLang: "--",
  };
}

function buildContextMenuActions(workflowRoot: DocumentWorkflowRootSummary) {
  const handoffComplete = workflowRoot.handoffComplete ?? false;
  const handoffReady = workflowRoot.handoffReady ?? false;
  const exportReady = workflowRoot.exportReady ?? handoffComplete;
  const readinessReason = workflowRoot.readinessReason ?? "This workflow root is not ready yet.";
  return [
    {
      disabled: false,
      kind: "create-target",
      label: "New target language translation",
    },
    {
      disabled: !exportReady,
      kind: "create-pivot",
      label: "New pivot translation",
      reason: exportReady
        ? undefined
        : handoffComplete
          ? readinessReason
          : "Only handed-off translation steps can seed pivot translations.",
    },
    {
      disabled: !handoffReady,
      kind: "handoff",
      label: "Handoff",
      reason: handoffReady ? undefined : readinessReason,
    },
    {
      disabled: !exportReady,
      kind: "export",
      label: "Export",
      reason: exportReady
        ? undefined
        : handoffComplete
          ? readinessReason
          : "Only handed-off translation steps can export artifacts.",
    },
  ] satisfies ExplorerAction[];
}
