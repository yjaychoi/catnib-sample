import { fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { SourceTokenCell } from "./SourceTokenCell";

const sourceTokens = [
  { endOffset: 6, startOffset: 0, tokenId: "tok:0:6", value: "Alpha " },
  {
    endOffset: 49,
    startOffset: 6,
    tokenId: "tok:6:49",
    value: "<ph:linebreak;_id=7;_class=explicit-event/>",
  },
  { endOffset: 54, startOffset: 49, tokenId: "tok:49:54", value: "Omega" },
];

function setPlatform(value: string) {
  Object.defineProperty(window.navigator, "platform", {
    configurable: true,
    value,
  });
}

describe("SourceTokenCell", () => {
  afterEach(() => {
    vi.restoreAllMocks();
    setPlatform("MacIntel");
  });

  it("does not split or insert on a plain source word click", () => {
    const onSplit = vi.fn();
    const onInsertTag = vi.fn();

    render(
      <SourceTokenCell
        busy={false}
        onInsertTag={onInsertTag}
        onSelectRow={vi.fn()}
        onSplit={onSplit}
        segmentId="segment-1"
        sourceTokens={sourceTokens}
        tagInsertionEnabled
      />
    );

    fireEvent.click(screen.getByTitle("Ctrl-click to split after this token."));
    expect(onSplit).not.toHaveBeenCalled();
    expect(onInsertTag).not.toHaveBeenCalled();
  });

  it("splits on Command-click for macOS word tokens", () => {
    setPlatform("MacIntel");
    const onSplit = vi.fn();

    render(
      <SourceTokenCell
        busy={false}
        onSelectRow={vi.fn()}
        onSplit={onSplit}
        segmentId="segment-1"
        sourceTokens={sourceTokens}
      />
    );

    fireEvent.click(screen.getByTitle("Command-click to split after this token."), {
      metaKey: true,
    });
    expect(onSplit).toHaveBeenCalledWith("segment-1", sourceTokens[0]);
  });

  it("splits on Ctrl-click for non-mac inline tags", () => {
    setPlatform("Win32");
    const onSplit = vi.fn();

    render(
      <SourceTokenCell
        busy={false}
        onSelectRow={vi.fn()}
        onSplit={onSplit}
        segmentId="segment-1"
        sourceTokens={sourceTokens}
      />
    );

    fireEvent.click(screen.getByTitle("Ctrl-click to split after this tag."), { ctrlKey: true });
    expect(onSplit).toHaveBeenCalledWith("segment-1", sourceTokens[1]);
  });

  it("selects the row and inserts the source tag on plain inline-tag click when enabled", () => {
    const onInsertTag = vi.fn();
    const onSelectRow = vi.fn();

    render(
      <SourceTokenCell
        busy={false}
        onInsertTag={onInsertTag}
        onSelectRow={onSelectRow}
        onSplit={vi.fn()}
        segmentId="segment-1"
        sourceTokens={sourceTokens}
        tagInsertionEnabled
      />
    );

    fireEvent.click(
      screen.getByTitle(
        "Click to insert into the same-row target. Command-click to split after this tag."
      )
    );

    expect(onSelectRow).toHaveBeenCalled();
    expect(onInsertTag).toHaveBeenCalledWith(
      "segment-1",
      sourceTokens[1],
      expect.objectContaining({ kind: "ph", shape: "self-closing" })
    );
  });
});
