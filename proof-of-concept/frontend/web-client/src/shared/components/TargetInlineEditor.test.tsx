import { createRef, useState } from "react";
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { InlineMarkupChip } from "./InlineMarkupChip";
import { TargetInlineEditor, type TargetInlineEditorHandle } from "./TargetInlineEditor";
import { parseInlineMarkupToken } from "../inline/inlineMarkup";

const rawInlineTag = "<ph:linebreak;_id=7;_class=explicit-event/>";
const rawOpeningFmtTag = "<fmt:bold;_id=wrap-1>";
const rawClosingFmtTag = "</fmt:bold;_id=wrap-1>";
const rawCodeTag = "<code:tab>";

function renderEditor(
  initialValue = `Alpha${rawInlineTag}Beta`,
  allowedRawTokenCounts: ReadonlyMap<string, number> = new Map([[rawInlineTag, 1]]),
  options: { onConfirmShortcut?: () => void } = {}
) {
  const ref = createRef<TargetInlineEditorHandle>();

  function Harness() {
    const [value, setValue] = useState(initialValue);
    const [changeCount, setChangeCount] = useState(0);
    return (
      <>
        <TargetInlineEditor
          allowedRawTokenCounts={allowedRawTokenCounts}
          ariaLabel="Target editor"
          onChange={(nextValue) => {
            setValue(nextValue);
            setChangeCount((current) => current + 1);
          }}
          onConfirmShortcut={options.onConfirmShortcut}
          onSelectionChange={() => undefined}
          ref={ref}
          value={value}
        />
        <output data-testid="raw-value">{value}</output>
        <output data-testid="change-count">{changeCount}</output>
      </>
    );
  }

  render(<Harness />);

  const editor = screen.getByRole("textbox", { name: "Target editor" });
  const getRawValue = () => screen.getByTestId("raw-value").textContent ?? "";
  const getChangeCount = () => Number(screen.getByTestId("change-count").textContent ?? "0");

  function selectRawRange(start: number, end = start) {
    act(() => {
      ref.current?.focusSelection({ end, start });
    });
  }

  return { editor, getChangeCount, getRawValue, selectRawRange };
}

function createClipboardData() {
  const store = new Map<string, string>();
  return {
    getData: vi.fn((type: string) => store.get(type) ?? ""),
    setData: vi.fn((type: string, value: string) => {
      store.set(type, value);
    }),
  };
}

function chipToneClass(element: Element | null): string | undefined {
  return Array.from(element?.classList ?? []).find((value) =>
    value.startsWith("inline-markup-chip--tone-")
  );
}

function setPlatform(value: string) {
  Object.defineProperty(window.navigator, "platform", {
    configurable: true,
    value,
  });
}

describe("TargetInlineEditor", () => {
  afterEach(() => {
    vi.restoreAllMocks();
    setPlatform("MacIntel");
  });

  it("highlights chips that fall inside the current selection", async () => {
    const { editor, selectRawRange } = renderEditor();

    selectRawRange(5, 5 + rawInlineTag.length);

    await waitFor(() =>
      expect(editor.querySelector("[data-raw-token]")?.getAttribute("data-inline-selected")).toBe(
        "true"
      )
    );
  });

  it("copies selected mixed text and tags as raw inline markup", () => {
    const { editor, selectRawRange } = renderEditor();
    const clipboardData = createClipboardData();

    selectRawRange(0, `Alpha${rawInlineTag}`.length);
    fireEvent.copy(editor, { clipboardData });

    expect(clipboardData.setData).toHaveBeenCalledWith("text/plain", `Alpha${rawInlineTag}`);
  });

  it("cuts selected tags as raw inline markup and removes them from the editor model", async () => {
    const { editor, getRawValue, selectRawRange } = renderEditor();
    const clipboardData = createClipboardData();

    selectRawRange(5, 5 + rawInlineTag.length);
    fireEvent.cut(editor, { clipboardData });

    expect(clipboardData.setData).toHaveBeenCalledWith("text/plain", rawInlineTag);
    await waitFor(() => expect(getRawValue()).toBe("AlphaBeta"));
  });

  it("parses pasted raw tags back into chips", async () => {
    const { editor, getRawValue, selectRawRange } = renderEditor("AlphaBeta");

    selectRawRange(5);
    fireEvent.paste(editor, {
      clipboardData: {
        getData: () => rawInlineTag,
      },
    });

    await waitFor(() => expect(getRawValue()).toBe(`Alpha${rawInlineTag}Beta`));
    expect(within(editor).getByText("linebreak")).not.toBeNull();
  });

  it("drops a trailing pasted newline before it reaches the editor model", async () => {
    const { editor, getRawValue, selectRawRange } = renderEditor("Alpha", new Map());

    selectRawRange(5);
    fireEvent.paste(editor, {
      clipboardData: {
        getData: () => "Beta\n",
      },
    });

    await waitFor(() => expect(getRawValue()).toBe("AlphaBeta"));
  });

  it("normalizes pasted internal newlines to spaces", async () => {
    const { editor, getRawValue, selectRawRange } = renderEditor("Alpha", new Map());

    selectRawRange(5);
    fireEvent.paste(editor, {
      clipboardData: {
        getData: () => "Beta\nGamma",
      },
    });

    await waitFor(() => expect(getRawValue()).toBe("AlphaBeta Gamma"));
  });

  it("commits IME composition only once after the final composed text is available", async () => {
    const { editor, getChangeCount, getRawValue } = renderEditor("Alpha", new Map());

    fireEvent.focus(editor);
    fireEvent.compositionStart(editor);

    const textNode = editor.querySelector('[data-inline-text="true"]')?.firstChild;
    expect(textNode).not.toBeNull();
    if (!textNode) {
      throw new Error("Target editor text node not found");
    }

    textNode.textContent = "Alphaㅎ";
    fireEvent.input(editor, { data: "ㅎ", inputType: "insertCompositionText", isComposing: true });
    expect(getRawValue()).toBe("Alpha");
    expect(getChangeCount()).toBe(0);

    textNode.textContent = "Alpha한";
    fireEvent.compositionEnd(editor, { data: "한" });
    fireEvent.input(editor, { data: "한", inputType: "insertText" });

    await waitFor(() => expect(getRawValue()).toBe("Alpha한"));
    expect(getChangeCount()).toBe(1);
  });

  it("uses sanitized hover text for target chips instead of exposing raw placeholder metadata", () => {
    const { editor } = renderEditor();

    const chip = editor.querySelector("[data-raw-token]");
    expect(chip).not.toBeNull();
    expect(chip?.getAttribute("title")).toBe("ph linebreak");
    expect(chip?.getAttribute("title")).not.toContain("_id");
    expect(chip?.getAttribute("title")).not.toContain("_class");
  });

  it("uses the same tone family for matching source and target chips", () => {
    const parsed = parseInlineMarkupToken(rawInlineTag);
    expect(parsed).not.toBeNull();
    if (!parsed) {
      throw new Error("Inline markup token failed to parse");
    }

    const { editor } = renderEditor();
    const { container } = render(
      <InlineMarkupChip className="source-inline-chip" parsed={parsed} rawToken={rawInlineTag} />
    );

    const targetChip = editor.querySelector("[data-raw-token]");
    const sourceChip = container.querySelector("[data-raw-token]");
    expect(targetChip).not.toBeNull();
    expect(sourceChip).not.toBeNull();

    const targetTone = chipToneClass(targetChip);
    const sourceTone = chipToneClass(sourceChip);

    expect(targetTone).toBe(sourceTone);
  });

  it("renders malformed inline-tag syntax as plain text instead of a protected chip", () => {
    const invalidPlaceholder = "<ph:linebreak;_id=999;_class=explicit-event";
    const { editor } = renderEditor(`Literal${invalidPlaceholder}`, new Map());

    expect(editor.querySelectorAll("[data-raw-token]")).toHaveLength(0);
    expect(editor.textContent).toContain(`Literal${invalidPlaceholder}`);
  });

  it("renders within-budget recognized tags as semantic chips and overflow as neutral chips", () => {
    const { editor, getRawValue } = renderEditor(`${rawInlineTag}${rawInlineTag}`);

    expect(getRawValue()).toBe(`${rawInlineTag}${rawInlineTag}`);
    const chips = editor.querySelectorAll("[data-raw-token]");
    expect(chips).toHaveLength(2);
    expect(chipToneClass(chips[0])).not.toBe("inline-markup-chip--tone-neutral");
    expect(chipToneClass(chips[1])).toBe("inline-markup-chip--tone-neutral");
  });

  it("renders recognized source-absent closing fmt tags as neutral chips", () => {
    const { editor } = renderEditor(rawClosingFmtTag, new Map([[rawOpeningFmtTag, 1]]));

    const chip = editor.querySelector("[data-raw-token]");
    expect(chip).not.toBeNull();
    expect(chipToneClass(chip)).toBe("inline-markup-chip--tone-neutral");
    expect(editor.textContent).not.toContain(rawClosingFmtTag);
  });

  it("renders recognized source-absent code tags as neutral chips", () => {
    const { editor } = renderEditor(rawCodeTag, new Map());

    const chip = editor.querySelector("[data-raw-token]");
    expect(chip).not.toBeNull();
    expect(chipToneClass(chip)).toBe("inline-markup-chip--tone-neutral");
    expect(editor.textContent).not.toContain(rawCodeTag);
  });

  it("renders recognized source-absent ph tags as neutral chips", () => {
    const { editor } = renderEditor(rawInlineTag, new Map());

    const chip = editor.querySelector("[data-raw-token]");
    expect(chip).not.toBeNull();
    expect(chipToneClass(chip)).toBe("inline-markup-chip--tone-neutral");
    expect(editor.textContent).not.toContain(rawInlineTag);
  });

  it("does not insert raw newline characters for line-break input events", async () => {
    const { editor, getRawValue, selectRawRange } = renderEditor("Alpha", new Map());

    fireEvent.focus(editor);
    selectRawRange(5);
    fireEvent(
      editor,
      new InputEvent("beforeinput", {
        bubbles: true,
        cancelable: true,
        data: null,
        inputType: "insertLineBreak",
      })
    );
    fireEvent(
      editor,
      new InputEvent("beforeinput", {
        bubbles: true,
        cancelable: true,
        data: null,
        inputType: "insertParagraph",
      })
    );

    await waitFor(() => expect(getRawValue()).toBe("Alpha"));
  });

  it("deletes emoji as one code point instead of corrupting a surrogate pair", async () => {
    const { editor, getRawValue, selectRawRange } = renderEditor("A😀B", new Map());

    fireEvent.focus(editor);
    selectRawRange(2);
    fireEvent.keyDown(editor, { key: "Backspace" });

    await waitFor(() => expect(getRawValue()).toBe("AB"));
  });

  it("fires the confirm shortcut on Command+Enter for macOS", () => {
    setPlatform("MacIntel");
    const onConfirmShortcut = vi.fn();
    const { editor } = renderEditor("Alpha", new Map(), { onConfirmShortcut });

    fireEvent.focus(editor);
    fireEvent.keyDown(editor, { code: "Enter", key: "Enter", metaKey: true });

    expect(onConfirmShortcut).toHaveBeenCalledTimes(1);
  });

  it("fires the confirm shortcut on Ctrl+Enter for non-mac platforms", () => {
    setPlatform("Win32");
    const onConfirmShortcut = vi.fn();
    const { editor } = renderEditor("Alpha", new Map(), { onConfirmShortcut });

    fireEvent.focus(editor);
    fireEvent.keyDown(editor, { code: "Enter", key: "Enter", ctrlKey: true });

    expect(onConfirmShortcut).toHaveBeenCalledTimes(1);
  });

  it("restores a collapsed selection after leading chips into the following text node", () => {
    const inlineCounts = new Map([
      [rawInlineTag, 1],
      [rawOpeningFmtTag, 1],
      [rawClosingFmtTag, 1],
    ]);
    const { selectRawRange } = renderEditor(
      `${rawInlineTag}${rawOpeningFmtTag}${rawClosingFmtTag}Beta`,
      inlineCounts
    );

    selectRawRange(rawInlineTag.length + rawOpeningFmtTag.length + rawClosingFmtTag.length);

    const selection = window.getSelection();
    expect(selection).not.toBeNull();
    expect(selection?.anchorNode?.nodeType).toBe(Node.TEXT_NODE);
    expect(selection?.anchorNode?.textContent).toContain("Beta");
    expect(selection?.anchorOffset).toBe(0);
  });
});
