import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { ExplorerView } from "./ExplorerView";

describe("ExplorerView", () => {
  it("groups documents under language-pair roots and opens documents from the tree", async () => {
    const user = userEvent.setup();
    const onOpenDocument = vi.fn();

    render(
      <ExplorerView
        activeDocumentId={null}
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
        onOpenDocument={onOpenDocument}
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

    expect(onOpenDocument).toHaveBeenCalledWith({
      id: "doc-1",
      name: "manual/chapter-one.xliff",
    });
  }, 10000);

  it("models document workflow context menus based on handoff state", async () => {
    const user = userEvent.setup();

    render(
      <ExplorerView
        activeDocumentId={null}
        currentProject={{ id: "project-1", name: "Catnib Docs" }}
        documents={[
          {
            id: "doc-1",
            name: "manual/chapter-one.xliff",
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

    expect(screen.getByRole("menu")).not.toBeNull();
    expect(screen.getByRole("button", { name: /new target language translation/i })).not.toBeNull();
    expect(screen.getByRole("button", { name: /new pivot translation/i })).not.toBeNull();
    expect(screen.getByRole("button", { name: /export/i })).not.toBeNull();
  });
});
