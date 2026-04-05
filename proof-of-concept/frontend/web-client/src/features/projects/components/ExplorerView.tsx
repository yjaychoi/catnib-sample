import { useState } from "react";
import type { DocumentSummary, ProjectSummary } from "../../../api/generated";
import { Icon } from "../../../shared/components/Icon";
import { ScrollContainer } from "../../../shared/components/ScrollContainer";
import { fileVisualForName } from "../../../shared/fileVisual";

type ExplorerTreeNode =
  | {
      key: string;
      kind: "folder";
      label: string;
      children: ExplorerTreeNode[];
      depth: number;
    }
  | {
      key: string;
      kind: "document";
      label: string;
      depth: number;
      document: Pick<DocumentSummary, "id" | "name">;
    };

export function ExplorerView({
  activeDocumentId,
  currentProject,
  documents,
  onOpenDocument,
  onOpenProjectDialog,
}: {
  activeDocumentId: string | null;
  currentProject: ProjectSummary | null;
  documents: DocumentSummary[];
  onOpenDocument: (documentSummary: Pick<DocumentSummary, "id" | "name">) => void;
  onOpenProjectDialog: () => void;
}) {
  const [collapsedFolders, setCollapsedFolders] = useState<Set<string>>(() => new Set());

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

  const tree = buildExplorerTree(documents);

  return (
    <div className="explorer-view">
      <ScrollContainer axis="y" className="explorer-tree">
        {tree.map((node) => (
          <ExplorerNode
            activeDocumentId={activeDocumentId}
            collapsedFolders={collapsedFolders}
            key={node.key}
            node={node}
            onOpenDocument={onOpenDocument}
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
    </div>
  );
}

function ExplorerNode({
  activeDocumentId,
  collapsedFolders,
  node,
  onOpenDocument,
  onToggleFolder,
}: {
  activeDocumentId: string | null;
  collapsedFolders: Set<string>;
  node: ExplorerTreeNode;
  onOpenDocument: (documentSummary: Pick<DocumentSummary, "id" | "name">) => void;
  onToggleFolder: (folderKey: string) => void;
}) {
  if (node.kind === "document") {
    const visual = fileVisualForName(node.document.name);
    return (
      <button
        className={`explorer-tree-row explorer-tree-row--document ${
          node.document.id === activeDocumentId ? "sidebar-selected" : "hover-surface"
        }`}
        onClick={() => onOpenDocument(node.document)}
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

  const collapsible = node.kind === "folder";
  const expanded = !collapsedFolders.has(node.key);

  return (
    <>
      {collapsible ? (
        <button
          aria-expanded={expanded}
          className="explorer-tree-row explorer-tree-row--folder hover-surface"
          onClick={() => onToggleFolder(node.key)}
          style={{ paddingLeft: treeRowPadding(node.depth) }}
          type="button"
        >
          <span className="explorer-tree-row__content">
            <Icon
              className="icon-md explorer-tree-row__icon explorer-tree-row__icon--folder"
              name={expanded ? "folder_open" : "folder"}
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
      ) : null}
      {expanded
        ? node.children.map((child) => (
            <ExplorerNode
              activeDocumentId={activeDocumentId}
              collapsedFolders={collapsedFolders}
              key={child.key}
              node={child}
              onOpenDocument={onOpenDocument}
              onToggleFolder={onToggleFolder}
            />
          ))
        : null}
    </>
  );
}

function buildExplorerTree(documents: DocumentSummary[]): ExplorerTreeNode[] {
  const root: ExplorerTreeNode = {
    children: [],
    depth: 0,
    key: "folder:root",
    kind: "folder",
    label: "root",
  };

  for (const documentSummary of documents) {
    const parts = (documentSummary.name ?? "Untitled document").split("/").filter(Boolean);
    if (parts.length === 0 || !documentSummary.id) {
      continue;
    }

    let current = root;
    for (let index = 0; index < parts.length; index += 1) {
      const part = parts[index];
      const isLeaf = index === parts.length - 1;
      if (isLeaf) {
        current.children.push({
          depth: index + 1,
          document: { id: documentSummary.id, name: documentSummary.name },
          key: `document:${documentSummary.id}`,
          kind: "document",
          label: part,
        });
        continue;
      }

      let folder = current.children.find(
        (child): child is Extract<ExplorerTreeNode, { kind: "folder" }> =>
          child.kind === "folder" && child.label === part
      );

      if (!folder) {
        folder = {
          children: [],
          depth: index + 1,
          key: `folder:${parts.slice(0, index + 1).join("/")}`,
          kind: "folder",
          label: part,
        };
        current.children.push(folder);
      }

      current = folder;
    }
  }

  const sortedRoot = sortExplorerNode(root);
  return sortedRoot.kind === "folder" ? sortedRoot.children : [];
}

function sortExplorerNode(node: ExplorerTreeNode): ExplorerTreeNode {
  if (node.kind === "document") {
    return node;
  }

  return {
    ...node,
    children: node.children.map(sortExplorerNode).sort((left, right) => {
      if (left.kind !== right.kind) {
        return left.kind === "folder" ? -1 : 1;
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
