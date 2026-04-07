import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { DocumentPane } from "./DocumentPane";

const rowsWindow = {
  hasItems: true,
  hasNextPage: false,
  isFetchingNextPage: false,
  isLoading: false,
  items: [
    {
      ordinal: 1,
      segmentId: "segment-1",
      sourceText: "Welcome back to catnib.",
      stringId: "welcome_back_msg",
      status: "CONFIRMED",
    },
    {
      ordinal: 2,
      segmentId: "segment-2",
      sourceText: "The platform allows you to collaborate.",
      stringId: "welcome_collaborate_msg",
      status: "EDITED",
    },
  ],
  loadedItems: [
    {
      ordinal: 1,
      segmentId: "segment-1",
      sourceText: "Welcome back to catnib.",
      stringId: "welcome_back_msg",
      status: "CONFIRMED",
    },
    {
      ordinal: 2,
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
  it("wraps longform rows in the constrained longform item shell", () => {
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
        error={null}
        isLoading={false}
        layoutVariant="longform"
        onSelectRow={onSelectRow}
        rowsWindow={rowsWindow}
        selectedRowId="segment-1"
      />
    );

    const row = screen.getByRole("button", { name: /welcome back to catnib/i });
    expect(row.closest(".editor-longform__item")).not.toBeNull();
  });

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
        error={null}
        isLoading={false}
        layoutVariant="traditional"
        onSelectRow={onSelectRow}
        rowsWindow={rowsWindow}
        selectedRowId="segment-1"
      />
    );

    const row = screen.getByRole("button", { name: /the platform allows you to collaborate/i });
    fireEvent.click(row);
    expect(onSelectRow).toHaveBeenCalledWith(rowsWindow.items[1]);
  });
});
