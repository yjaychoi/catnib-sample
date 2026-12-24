import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { StringsListView } from "./StringsListView";

describe("StringsListView", () => {
  it("renders compact tag markers and dispatches semantic row selection", async () => {
    const onSelectRow = vi.fn();

    render(
      <StringsListView
        activeTab={{
          bottomPanelViews: ["preview", "comments", "problems"],
          documentId: "document-1",
          id: "document:project-1:document-1",
          kind: "document",
          projectId: "project-1",
          rightPaneKind: "metadata",
          stepId: null,
          title: "manual.xliff",
          workflowLabel: null,
        }}
        onSelectRow={onSelectRow}
        rows={[
          {
            id: "segment-1",
            idLabel: "NFDBB2FA9-tu2",
            kind: "document",
            statusIcon: "edit",
            statusTone: "orange",
            subtitle: null,
            title: "팀장은 </>하지만 </>예산은</> 아직 확정되지 않았다.",
            titleParts: [
              { type: "text", value: "팀장은 " },
              { type: "tag", value: "</>" },
              { type: "text", value: "하지만 " },
            ],
          },
        ]}
        rowsWindow={{
          hasItems: true,
          hasNextPage: false,
          isFetchingNextPage: false,
          isLoading: false,
          items: [
            {
              id: "segment-1",
              idLabel: "NFDBB2FA9-tu2",
              kind: "document",
              statusIcon: "edit",
              statusTone: "orange",
              subtitle: null,
              title: "팀장은 </>하지만 </>예산은</> 아직 확정되지 않았다.",
              titleParts: [
                { type: "text", value: "팀장은 " },
                { type: "tag", value: "</>" },
                { type: "text", value: "하지만 " },
              ],
            },
          ],
          loadedItems: [
            {
              id: "segment-1",
              idLabel: "NFDBB2FA9-tu2",
              kind: "document",
              statusIcon: "edit",
              statusTone: "orange",
              subtitle: null,
              title: "팀장은 </>하지만 </>예산은</> 아직 확정되지 않았다.",
              titleParts: [
                { type: "text", value: "팀장은 " },
                { type: "tag", value: "</>" },
                { type: "text", value: "하지만 " },
              ],
            },
          ],
          loadMoreForIndex: vi.fn(),
          total: 1,
        }}
        selectedRowId={null}
      />
    );

    expect(screen.getByText("</>")).toBeTruthy();

    fireEvent.click(screen.getByRole("button", { name: /nfdbb2fa9-tu2/i }));

    expect(onSelectRow).toHaveBeenCalledWith({ id: "segment-1", kind: "document" });
  }, 10000);
});
