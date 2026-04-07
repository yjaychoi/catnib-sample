import { fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { DocumentPane } from "./DocumentPane";

function setPlatform(value: string) {
  Object.defineProperty(window.navigator, "platform", {
    configurable: true,
    value,
  });
}

const rowsWindow = {
  hasItems: true,
  hasNextPage: false,
  isFetchingNextPage: false,
  isLoading: false,
  items: [
    {
      ordinal: 1,
      joinAllowedWithNext: false,
      joinBlockedReason: "Hard boundary",
      segmentId: "segment-1",
      sourceText: "Welcome back to catnib.",
      stringId: "welcome_back_msg",
      status: "CONFIRMED",
    },
    {
      ordinal: 2,
      joinAllowedWithNext: true,
      joinBlockedReason: undefined,
      segmentId: "segment-2",
      sourceText: "The platform allows you to collaborate.",
      stringId: "welcome_collaborate_msg",
      status: "EDITED",
    },
  ],
  loadedItems: [
    {
      ordinal: 1,
      joinAllowedWithNext: false,
      joinBlockedReason: "Hard boundary",
      segmentId: "segment-1",
      sourceText: "Welcome back to catnib.",
      stringId: "welcome_back_msg",
      status: "CONFIRMED",
    },
    {
      ordinal: 2,
      joinAllowedWithNext: true,
      joinBlockedReason: undefined,
      segmentId: "segment-2",
      sourceText: "The platform allows you to collaborate.",
      stringId: "welcome_collaborate_msg",
      status: "EDITED",
    },
  ],
  loadMoreForIndex: vi.fn(),
  total: 2,
};

describe("DocumentPane", () => {
  afterEach(() => {
    vi.restoreAllMocks();
    setPlatform("MacIntel");
  });

  it("wraps longform rows in the constrained longform item shell", () => {
    const onSelectRow = vi.fn();
    const { container } = render(
      <DocumentPane
        bootstrap={{
          activeSegmentation: {
            branchId: "branch-1",
            language: "ko-KR",
            ruleProfileId: "default",
            segmentCount: 2,
            segmentationId: "seg-1",
          },
          document: {
            id: "document-1",
            name: "manual.xliff",
            sourceLang: "ko-KR",
          },
        }}
        documentInteractionBusy={false}
        error={null}
        isLoading={false}
        layoutVariant="longform"
        onJoinNextRow={vi.fn()}
        onSelectRow={onSelectRow}
        onSplitRowToken={vi.fn()}
        rowsWindow={rowsWindow}
        selectedRowId="segment-1"
      />
    );

    expect(
      container.querySelector(".editor-longform__item .editor-longform__row--active")
    ).not.toBeNull();
  }, 10000);

  it("supports keyboard selection on document rows in the traditional layout", async () => {
    const onSelectRow = vi.fn();

    render(
      <DocumentPane
        bootstrap={{
          activeSegmentation: {
            branchId: "branch-1",
            language: "ko-KR",
            ruleProfileId: "default",
            segmentCount: 2,
            segmentationId: "seg-1",
          },
          document: {
            id: "document-1",
            name: "manual.xliff",
            sourceLang: "ko-KR",
          },
        }}
        documentInteractionBusy={false}
        error={null}
        isLoading={false}
        layoutVariant="traditional"
        onJoinNextRow={vi.fn()}
        onSelectRow={onSelectRow}
        onSplitRowToken={vi.fn()}
        rowsWindow={rowsWindow}
        selectedRowId="segment-1"
      />
    );

    const row = screen.getByRole("button", { name: /the platform allows you to collaborate/i });
    fireEvent.click(row);
    expect(onSelectRow).toHaveBeenCalledWith(rowsWindow.items[1]);
  });

  it("shows join affordances and split hints on the active document row", () => {
    setPlatform("MacIntel");
    render(
      <DocumentPane
        bootstrap={{
          activeSegmentation: {
            branchId: "branch-1",
            language: "ko-KR",
            ruleProfileId: "default",
            segmentCount: 2,
            segmentationId: "seg-1",
          },
          document: {
            id: "document-1",
            name: "manual.xliff",
            sourceLang: "ko-KR",
          },
        }}
        documentInteractionBusy={false}
        error={null}
        isLoading={false}
        layoutVariant="longform"
        onJoinNextRow={vi.fn()}
        onSelectRow={vi.fn()}
        onSplitRowToken={vi.fn()}
        rowsWindow={rowsWindow}
        selectedRowId="segment-2"
      />
    );

    expect(screen.getByText(/^Join next$/)).not.toBeNull();
    expect(screen.getByText(/click source tokens to split/i)).not.toBeNull();
  });

  it("routes source-token modifier clicks to the split callback", () => {
    setPlatform("MacIntel");
    const onSplitRowToken = vi.fn();

    render(
      <DocumentPane
        bootstrap={{
          activeSegmentation: {
            branchId: "branch-1",
            language: "ko-KR",
            ruleProfileId: "default",
            segmentCount: 2,
            segmentationId: "seg-1",
          },
          document: {
            id: "document-1",
            name: "manual.xliff",
            sourceLang: "ko-KR",
          },
        }}
        documentInteractionBusy={false}
        error={null}
        isLoading={false}
        layoutVariant="traditional"
        onJoinNextRow={vi.fn()}
        onSelectRow={vi.fn()}
        onSplitRowToken={onSplitRowToken}
        rowsWindow={rowsWindow}
        selectedRowId="segment-2"
      />
    );

    fireEvent.click(screen.getAllByTitle(/click to split after this token\./i)[0], {
      metaKey: true,
    });
    expect(onSplitRowToken).toHaveBeenCalledWith(
      rowsWindow.items[1],
      expect.objectContaining({ tokenId: "tok:0:4" })
    );
  });
});
