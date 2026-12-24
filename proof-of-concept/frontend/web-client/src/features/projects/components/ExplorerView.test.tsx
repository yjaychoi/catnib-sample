import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { ExplorerView } from "./ExplorerView";

describe("ExplorerView", () => {
  it("groups documents under language-pair roots and opens documents from the tree", async () => {
    const user = userEvent.setup();
    const onOpenDocument = vi.fn();

    render(
      <ExplorerView
        activeDocumentInstanceKey={null}
        currentProject={{ id: "project-1", name: "Catnib Docs" }}
        documents={[
          {
            id: "doc-1",
            name: "manual/chapter-one.xliff",
            sourceLang: "ko-KR",
            workflowRoots: [
              {
                handoffComplete: false,
                sourceLang: "ko-KR",
                status: "ACTIVE",
                stepId: "step-1",
                targetLang: "en-US",
              },
            ],
          },
          {
            id: "doc-2",
            name: "manual/chapter-two.xliff",
            sourceLang: "ko-KR",
            workflowRoots: [
              {
                handoffComplete: true,
                sourceLang: "en-US",
                status: "MATERIALIZED",
                stepId: "step-2",
                targetLang: "fr-FR",
              },
            ],
          },
        ]}
        onCreateTranslationStep={vi.fn()}
        onExportTranslationStep={vi.fn()}
        onHandoffTranslationStep={vi.fn()}
        onOpenDocument={(documentSummary) => onOpenDocument(documentSummary)}
        onOpenProjectDialog={vi.fn()}
      />
    );

    expect(screen.getByRole("button", { name: /ko-KR > en-US/i })).not.toBeNull();
    expect(screen.getByRole("button", { name: /en-US > fr-FR/i })).not.toBeNull();

    const [folderButton] = screen.getAllByRole("button", { name: /manual/i });
    expect(folderButton.getAttribute("aria-expanded")).toBe("true");

    await user.click(folderButton);
    expect(folderButton.getAttribute("aria-expanded")).toBe("false");

    await user.click(folderButton);
    await user.click(screen.getByRole("button", { name: /chapter-one\.xliff/i }));

    expect(onOpenDocument).toHaveBeenCalledWith(
      expect.objectContaining({
        id: "doc-1",
        name: "manual/chapter-one.xliff",
      })
    );
  }, 10000);

  it("keeps workflow actions visible in fixed order and disables unavailable actions", async () => {
    const user = userEvent.setup();

    render(
      <ExplorerView
        activeDocumentInstanceKey={null}
        currentProject={{ id: "project-1", name: "Catnib Docs" }}
        documents={[
          {
            id: "doc-1",
            name: "manual/chapter-one.xliff",
            sourceLang: "ko-KR",
            workflowRoots: [
              {
                handoffComplete: false,
                handoffReady: false,
                readinessReason: "Every row must be confirmed before handoff.",
                sourceLang: "ko-KR",
                status: "ACTIVE",
                stepId: "step-1",
                targetLang: "fr-FR",
                exportReady: false,
              },
            ],
          },
        ]}
        onCreateTranslationStep={vi.fn()}
        onExportTranslationStep={vi.fn()}
        onHandoffTranslationStep={vi.fn()}
        onOpenDocument={vi.fn()}
        onOpenProjectDialog={vi.fn()}
      />
    );

    await user.pointer([
      {
        keys: "[MouseRight]",
        target: screen.getByRole("button", { name: /chapter-one\.xliff/i }),
      },
    ]);

    const menu = screen.getByRole("menu");
    const labels = within(menu)
      .getAllByRole("button")
      .map((button) => button.textContent?.trim());

    expect(labels).toEqual([
      "New target language translation",
      "New pivot translation",
      "Handoff",
      "Export",
    ]);
    const pivotButton = screen.getByRole("button", { name: /new pivot translation/i });
    const handoffButton = screen.getByRole("button", { name: /handoff/i });
    const exportButton = screen.getByRole("button", { name: /export/i });

    expect(pivotButton.hasAttribute("disabled")).toBe(true);
    expect(handoffButton.hasAttribute("disabled")).toBe(true);
    expect(exportButton.hasAttribute("disabled")).toBe(true);
    expect(pivotButton.getAttribute("aria-disabled")).toBe("true");
    expect(handoffButton.getAttribute("aria-disabled")).toBe("true");
    expect(exportButton.getAttribute("aria-disabled")).toBe("true");
    expect(pivotButton.className).toContain("explorer-context-menu__action--disabled");
    expect(handoffButton.className).toContain("explorer-context-menu__action--disabled");
    expect(exportButton.className).toContain("explorer-context-menu__action--disabled");
  });

  it("highlights only the active workflow-root document instance", () => {
    render(
      <ExplorerView
        activeDocumentInstanceKey="doc-1:step-2"
        currentProject={{ id: "project-1", name: "Catnib Docs" }}
        documents={[
          {
            id: "doc-1",
            name: "manual/chapter-one.xliff",
            sourceLang: "ko-KR",
            workflowRoots: [
              {
                handoffComplete: false,
                sourceLang: "ko-KR",
                status: "ACTIVE",
                stepId: "step-1",
                targetLang: "en-US",
              },
              {
                handoffComplete: true,
                sourceLang: "en-US",
                status: "MATERIALIZED",
                stepId: "step-2",
                targetLang: "fr-FR",
              },
            ],
          },
        ]}
        onCreateTranslationStep={vi.fn()}
        onExportTranslationStep={vi.fn()}
        onHandoffTranslationStep={vi.fn()}
        onOpenDocument={vi.fn()}
        onOpenProjectDialog={vi.fn()}
      />
    );

    const selectedRows = document.querySelectorAll(".explorer-tree-row--document.sidebar-selected");
    expect(selectedRows).toHaveLength(1);
    expect(selectedRows[0]?.textContent).toMatch(/chapter-one\.xliff/i);
  });
});
