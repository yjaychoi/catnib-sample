import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { ExplorerView } from "./ExplorerView";

describe("ExplorerView", () => {
  it("toggles folder disclosure and opens documents from the tree", async () => {
    const user = userEvent.setup();
    const onOpenDocument = vi.fn();

    render(
      <ExplorerView
        activeDocumentId={null}
        currentProject={{ id: "project-1", name: "Catnib Docs" }}
        documents={[
          { id: "doc-1", name: "manual/chapter-one.xliff" },
          { id: "doc-2", name: "manual/chapter-two.xliff" },
        ]}
        onOpenDocument={onOpenDocument}
        onOpenProjectDialog={vi.fn()}
      />
    );

    const folderButton = screen.getByRole("button", { name: /manual/i });
    expect(folderButton.getAttribute("aria-expanded")).toBe("true");

    await user.click(folderButton);
    expect(folderButton.getAttribute("aria-expanded")).toBe("false");

    await user.click(folderButton);
    await user.click(screen.getByRole("button", { name: /chapter-one\.xliff/i }));

    expect(onOpenDocument).toHaveBeenCalledWith({
      id: "doc-1",
      name: "manual/chapter-one.xliff",
    });
  });
});
