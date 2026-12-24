import {
  type ClipboardEvent,
  type FormEvent,
  type ForwardedRef,
  forwardRef,
  useEffect,
  useEffectEvent,
  useImperativeHandle,
  useLayoutEffect,
  useMemo,
  useRef,
} from "react";
import {
  resolveInlineMarkupChipTone,
  visibleInlineMarkupLabel,
  type ParsedInlineMarkup,
} from "../inline/inlineMarkup";
import type { RawSelectionRange } from "../inline/targetInlineEditing";
import { classifyTargetInlineParts } from "../inline/targetInlinePolicy";
import {
  clamp,
  codePointLength,
  codePointOffsetFromCodeUnitOffset,
  codeUnitOffsetFromCodePointOffset,
  sliceByCodePoints,
} from "../inline/unicodeOffsets";
import { matchesHotkeyBinding, useHotkeyActionKeys } from "../hotkeys/hotkeys";

export type TargetInlineEditorHandle = {
  focusSelection: (selection: RawSelectionRange) => void;
  readValue: () => string;
};

type TargetInlineEditorProps = {
  ariaLabel: string;
  allowedRawTokenCounts?: ReadonlyMap<string, number>;
  disabled?: boolean;
  onChange: (value: string) => void;
  onConfirmShortcut?: () => void;
  onSelectionChange: (selection: RawSelectionRange, focused: boolean) => void;
  value: string;
};

type EditorLogicalPart =
  | { end: number; start: number; type: "text"; value: string }
  | {
      end: number;
      parsed: ParsedInlineMarkup;
      start: number;
      tone: "neutral" | "semantic";
      type: "markup";
      value: string;
    };

export const TargetInlineEditor = forwardRef(function TargetInlineEditor(
  {
    ariaLabel,
    allowedRawTokenCounts,
    disabled = false,
    onChange,
    onConfirmShortcut,
    onSelectionChange,
    value,
  }: TargetInlineEditorProps,
  ref: ForwardedRef<TargetInlineEditorHandle>
) {
  const rootRef = useRef<HTMLDivElement | null>(null);
  const lastSelectionRef = useRef<RawSelectionRange>({ end: 0, start: 0 });
  const pendingSelectionRef = useRef<RawSelectionRange | null>(null);
  const focusedRef = useRef(false);
  const isComposingRef = useRef(false);
  const skipNextInputValueRef = useRef<string | null>(null);
  const editorParts = useMemo(
    () => buildEditorParts(value, allowedRawTokenCounts),
    [allowedRawTokenCounts, value]
  );
  const editorMarkup = useMemo(() => buildEditorMarkup(editorParts), [editorParts]);
  const confirmShortcutKeys = useHotkeyActionKeys("document.confirmAndMoveNext");
  const publishSelection = useEffectEvent((selection: RawSelectionRange, focused: boolean) => {
    lastSelectionRef.current = selection;
    const root = rootRef.current;
    if (root && !isComposingRef.current) {
      applySelectedChipState(root, selection, focused);
    }
    onSelectionChange(selection, focused);
  });
  const triggerConfirmShortcut = useEffectEvent((keyboardEvent?: KeyboardEvent) => {
    if (isComposingRef.current || keyboardEvent?.isComposing) {
      finishComposition(true);
      requestAnimationFrame(() => {
        onConfirmShortcut?.();
      });
      return;
    }
    onConfirmShortcut?.();
  });

  useImperativeHandle(
    ref,
    () => ({
      focusSelection(selection: RawSelectionRange) {
        const root = rootRef.current;
        if (!root) {
          return;
        }
        pendingSelectionRef.current = selection;
        root.focus();
        applySelection(root, selection);
        publishSelection(selection, true);
      },
      readValue() {
        const root = rootRef.current;
        return root ? serializeEditor(root) : value;
      },
    }),
    [value]
  );

  useLayoutEffect(() => {
    const root = rootRef.current;
    if (!root || isComposingRef.current) {
      return;
    }

    const pending = pendingSelectionRef.current;
    if (pending) {
      applySelection(root, pending);
      pendingSelectionRef.current = null;
    }

    applySelectedChipState(root, lastSelectionRef.current, focusedRef.current);
  }, [editorMarkup]);

  useEffect(() => {
    function handleSelectionChange() {
      const root = rootRef.current;
      if (!root || !focusedRef.current) {
        return;
      }

      const selection = getSelectionRange(root);
      if (!selection) {
        return;
      }

      publishSelection(selection, true);
    }

    document.addEventListener("selectionchange", handleSelectionChange);
    return () => {
      document.removeEventListener("selectionchange", handleSelectionChange);
    };
  }, [onSelectionChange]);

  function syncSelection(focused: boolean) {
    const root = rootRef.current;
    if (!root) {
      return;
    }
    const selection = getSelectionRange(root) ?? lastSelectionRef.current;
    publishSelection(selection, focused);
  }

  function commitValue(
    nextValue: string,
    selection: RawSelectionRange,
    options: { focused?: boolean; preserveSelection?: boolean } = {}
  ) {
    const sanitizedValue = normalizeUnsupportedPlainText(nextValue);
    const focused = options.focused ?? true;
    const preserveSelection = options.preserveSelection ?? focused;
    const sanitizedSelection = normalizeSelection(selection, codePointLength(sanitizedValue));
    focusedRef.current = focused;
    pendingSelectionRef.current = preserveSelection ? sanitizedSelection : null;
    publishSelection(sanitizedSelection, focused);
    if (sanitizedValue !== value) {
      onChange(sanitizedValue);
    }
  }

  function handleInput(event: FormEvent<HTMLDivElement>) {
    if (disabled) {
      return;
    }

    const nativeEvent = event.nativeEvent as InputEvent | undefined;
    if (isComposingRef.current || nativeEvent?.isComposing) {
      return;
    }

    const root = rootRef.current;
    if (!root) {
      return;
    }

    const nextValue = serializeEditor(root);
    const selection = normalizeSelection(
      getSelectionRange(root) ?? lastSelectionRef.current,
      codePointLength(nextValue)
    );
    if (skipNextInputValueRef.current !== null && nextValue === skipNextInputValueRef.current) {
      skipNextInputValueRef.current = null;
      publishSelection(selection, true);
      return;
    }
    skipNextInputValueRef.current = null;
    if (nextValue === value) {
      publishSelection(selection, true);
      return;
    }
    commitValue(nextValue, selection);
  }

  function handleBeforeInput(event: FormEvent<HTMLDivElement>) {
    const nativeEvent = event.nativeEvent as InputEvent | undefined;
    if (!nativeEvent || disabled) {
      return;
    }

    const root = rootRef.current;
    if (!root) {
      return;
    }

    const selection = getSelectionRange(root) ?? lastSelectionRef.current;
    const normalized = normalizeSelection(selection, codePointLength(value));
    const inputType = nativeEvent.inputType;
    const composing =
      isComposingRef.current || nativeEvent.isComposing || inputType === "insertCompositionText";

    if (inputType === "insertLineBreak" || inputType === "insertParagraph") {
      event.preventDefault();
      return;
    }

    if (composing) {
      return;
    }

    if (inputType === "insertText") {
      event.preventDefault();
      const inserted = nativeEvent.data ?? "";
      const next = replaceRange(value, normalized, inserted);
      commitValue(next.value, next.selection);
      return;
    }

    if (inputType === "deleteContentBackward") {
      event.preventDefault();
      const next = deleteBackward(value, normalized, allowedRawTokenCounts);
      commitValue(next.value, next.selection);
      return;
    }

    if (inputType === "deleteContentForward") {
      event.preventDefault();
      const next = deleteForward(value, normalized, allowedRawTokenCounts);
      commitValue(next.value, next.selection);
    }
  }

  function handlePaste(event: ClipboardEvent<HTMLDivElement>) {
    event.preventDefault();
    if (disabled) {
      return;
    }

    const root = rootRef.current;
    if (!root) {
      return;
    }

    const selection = getSelectionRange(root) ?? lastSelectionRef.current;
    const text = event.clipboardData.getData("text/plain");
    const next = replaceRange(value, normalizeSelection(selection, codePointLength(value)), text);
    commitValue(next.value, next.selection);
  }

  function handleKeyDown(event: React.KeyboardEvent<HTMLDivElement>) {
    if (disabled) {
      return;
    }

    if (matchesHotkeyBinding(event, confirmShortcutKeys)) {
      event.preventDefault();
      triggerConfirmShortcut(event.nativeEvent);
      return;
    }

    if (isComposingRef.current || event.nativeEvent.isComposing) {
      return;
    }

    const root = rootRef.current;
    if (!root) {
      return;
    }

    const selection = normalizeSelection(
      getSelectionRange(root) ?? lastSelectionRef.current,
      codePointLength(value)
    );

    if (event.key === "Backspace") {
      event.preventDefault();
      const next = deleteBackward(value, selection, allowedRawTokenCounts);
      commitValue(next.value, next.selection);
      return;
    }

    if (event.key === "Delete") {
      event.preventDefault();
      const next = deleteForward(value, selection, allowedRawTokenCounts);
      commitValue(next.value, next.selection);
    }
  }

  function finishComposition(focused: boolean) {
    const root = rootRef.current;
    isComposingRef.current = false;
    focusedRef.current = focused;
    if (!root) {
      return;
    }

    const nextValue = serializeEditor(root);
    const selection = normalizeSelection(
      getSelectionRange(root) ?? lastSelectionRef.current,
      codePointLength(nextValue)
    );
    skipNextInputValueRef.current = nextValue;
    commitValue(nextValue, selection, {
      focused,
      preserveSelection: focused,
    });
  }

  return (
    <div
      aria-label={ariaLabel}
      className={`target-inline-editor${disabled ? " target-inline-editor-disabled" : ""}`}
      contentEditable={!disabled}
      dangerouslySetInnerHTML={{ __html: editorMarkup }}
      data-placeholder="Translate here. Source tags insert as protected chips."
      onBeforeInput={handleBeforeInput}
      onBlur={() => {
        if (isComposingRef.current) {
          finishComposition(false);
          return;
        }
        focusedRef.current = false;
        syncSelection(false);
      }}
      onCompositionEnd={() => finishComposition(true)}
      onCompositionStart={() => {
        isComposingRef.current = true;
        skipNextInputValueRef.current = null;
        focusedRef.current = true;
      }}
      onCopy={handleCopy}
      onCut={handleCut}
      onFocus={() => {
        focusedRef.current = true;
        syncSelection(true);
      }}
      onInput={handleInput}
      onKeyDown={handleKeyDown}
      onKeyUp={() => syncSelection(true)}
      onMouseUp={() => syncSelection(true)}
      onPaste={handlePaste}
      ref={rootRef}
      role="textbox"
      spellCheck={false}
      suppressContentEditableWarning
      tabIndex={disabled ? -1 : 0}
    />
  );

  function handleCopy(event: ClipboardEvent<HTMLDivElement>) {
    const root = rootRef.current;
    if (!root) {
      return;
    }

    const selection = getSelectionRange(root) ?? lastSelectionRef.current;
    const normalized = normalizeSelection(selection, codePointLength(value));
    if (normalized.start === normalized.end) {
      return;
    }

    event.preventDefault();
    event.clipboardData?.setData(
      "text/plain",
      sliceByCodePoints(value, normalized.start, normalized.end)
    );
  }

  function handleCut(event: ClipboardEvent<HTMLDivElement>) {
    const root = rootRef.current;
    if (!root) {
      return;
    }

    const selection = getSelectionRange(root) ?? lastSelectionRef.current;
    const normalized = normalizeSelection(selection, codePointLength(value));
    if (normalized.start === normalized.end) {
      return;
    }

    event.preventDefault();
    event.clipboardData?.setData(
      "text/plain",
      sliceByCodePoints(value, normalized.start, normalized.end)
    );
    if (disabled) {
      return;
    }

    const next = replaceRange(value, normalized, "");
    commitValue(next.value, next.selection);
  }
});

function buildEditorMarkup(parts: EditorLogicalPart[]): string {
  return parts
    .map((part) =>
      part.type === "text"
        ? `<span data-inline-text="true">${escapeHtml(part.value)}</span>`
        : renderMarkupSpan(part.value, part.parsed, part.tone)
    )
    .join("");
}

function serializeEditor(root: HTMLDivElement): string {
  let out = "";
  root.childNodes.forEach((child) => {
    out += serializeNode(child);
  });
  return out;
}

function serializeNode(node: Node): string {
  if (node.nodeType === Node.TEXT_NODE) {
    return node.textContent ?? "";
  }

  if (node.nodeType !== Node.ELEMENT_NODE) {
    return "";
  }

  const element = node as HTMLElement;
  const rawToken = element.dataset.rawToken;
  if (rawToken) {
    return rawToken;
  }

  if (element.tagName === "BR") {
    return "\n";
  }

  let out = "";
  node.childNodes.forEach((child) => {
    out += serializeNode(child);
  });
  return out;
}

function renderMarkupSpan(
  rawToken: string,
  parsed: ParsedInlineMarkup,
  tone: "neutral" | "semantic"
): string {
  const visibleSemantics = parsed.semantics.filter((semantic) => !semantic.metadata);
  const chipTitle = visibleInlineMarkupLabel(parsed);
  const chipToneClass =
    tone === "neutral"
      ? "inline-markup-chip--tone-neutral"
      : `inline-markup-chip--tone-${resolveInlineMarkupChipTone(parsed)}`;
  let inner = "";

  if (visibleSemantics.length === 0) {
    inner = escapeHtml(parsed.shape === "closing" ? `/${parsed.fallback}` : parsed.fallback);
  } else {
    if (parsed.shape === "closing") {
      inner += '<span class="inline-markup-slash">/</span>';
    }
    if (parsed.kind === "ph") {
      inner += '<span class="inline-markup-kind">ph</span>';
    }
    inner += visibleSemantics
      .map((semantic, index) => {
        const separator = index > 0 ? '<span class="inline-markup-separator">·</span>' : "";
        const color = toCssColor(semantic.value);
        const content = color
          ? `<span class="inline-markup-color-swatch" style="background-color: ${escapeAttribute(
              color
            )}" title="${escapeAttribute(semantic.value ?? color)}"></span><span>${escapeHtml(
              semantic.key
            )}</span>`
          : `<span>${escapeHtml(
              semantic.value ? `${semantic.key}=${semantic.value}` : semantic.key
            )}</span>`;
        return `<span class="inline-markup-semantic">${separator}${content}</span>`;
      })
      .join("");
  }

  return (
    `<span class="inline-markup-chip inline-markup-chip-${parsed.shape} ${chipToneClass} target-inline-chip" ` +
    `data-inline-markup-chip="true" data-raw-token="${escapeAttribute(rawToken)}" ` +
    `${chipTitle ? `title="${escapeAttribute(chipTitle)}" ` : ""}` +
    'contenteditable="false">' +
    `${inner}</span>`
  );
}

function normalizeUnsupportedPlainText(value: string): string {
  if (!value.includes("\n") && !value.includes("\r")) {
    return value;
  }

  const normalized = value.replace(/\r\n?/g, "\n");
  let out = "";
  for (let index = 0; index < normalized.length; index += 1) {
    const current = normalized[index];
    if (current !== "\n") {
      out += current;
      continue;
    }

    let nextIndex = index + 1;
    while (nextIndex < normalized.length && normalized[nextIndex] === "\n") {
      nextIndex += 1;
    }

    const previousChar = out.length > 0 ? out[out.length - 1] : "";
    const nextChar = nextIndex < normalized.length ? normalized[nextIndex] : "";
    const previousIsWhitespace = previousChar !== "" && /\s/u.test(previousChar);
    const nextIsWhitespace = nextChar !== "" && /\s/u.test(nextChar);
    if (previousChar !== "" && nextChar !== "" && !previousIsWhitespace && !nextIsWhitespace) {
      out += " ";
    }
    index = nextIndex - 1;
  }
  return out;
}

function deleteBackward(
  currentValue: string,
  selection: RawSelectionRange,
  allowedRawTokenCounts?: ReadonlyMap<string, number>
): { selection: RawSelectionRange; value: string } {
  if (selection.start !== selection.end) {
    return replaceRange(currentValue, selection, "");
  }

  if (selection.start === 0) {
    return { selection, value: currentValue };
  }

  const parts = buildEditorParts(currentValue, allowedRawTokenCounts);
  const precedingMarkup = parts.find(
    (part) => part.type === "markup" && part.end === selection.start
  );
  if (precedingMarkup) {
    return replaceRange(
      currentValue,
      { end: precedingMarkup.end, start: precedingMarkup.start },
      ""
    );
  }

  return replaceRange(currentValue, { end: selection.start, start: selection.start - 1 }, "");
}

function deleteForward(
  currentValue: string,
  selection: RawSelectionRange,
  allowedRawTokenCounts?: ReadonlyMap<string, number>
): { selection: RawSelectionRange; value: string } {
  if (selection.start !== selection.end) {
    return replaceRange(currentValue, selection, "");
  }

  if (selection.end >= codePointLength(currentValue)) {
    return { selection, value: currentValue };
  }

  const parts = buildEditorParts(currentValue, allowedRawTokenCounts);
  const followingMarkup = parts.find(
    (part) => part.type === "markup" && part.start === selection.end
  );
  if (followingMarkup) {
    return replaceRange(
      currentValue,
      { end: followingMarkup.end, start: followingMarkup.start },
      ""
    );
  }

  return replaceRange(currentValue, { end: selection.end + 1, start: selection.end }, "");
}

function buildEditorParts(
  value: string,
  allowedRawTokenCounts?: ReadonlyMap<string, number>
): EditorLogicalPart[] {
  const parts: EditorLogicalPart[] = [];
  let cursor = 0;

  for (const part of classifyTargetInlineParts(value, allowedRawTokenCounts)) {
    if (part.type === "markup") {
      const start = cursor;
      const end = cursor + codePointLength(part.value);
      parts.push({
        end,
        parsed: part.parsed,
        start,
        tone: part.tone,
        type: "markup",
        value: part.value,
      });
      cursor = end;
      continue;
    }

    if (!part.value) {
      continue;
    }

    const start = cursor;
    const end = cursor + codePointLength(part.value);
    const previous = parts.at(-1);
    if (previous?.type === "text") {
      previous.value += part.value;
      previous.end = end;
    } else {
      parts.push({ end, start, type: "text", value: part.value });
    }
    cursor = end;
  }

  return parts;
}

function getSelectionRange(root: HTMLDivElement): RawSelectionRange | null {
  const selection = window.getSelection();
  if (!selection || selection.rangeCount === 0) {
    return null;
  }

  const range = selection.getRangeAt(0);
  if (!root.contains(range.startContainer) || !root.contains(range.endContainer)) {
    return null;
  }

  const start = offsetFromDomPoint(root, range.startContainer, range.startOffset);
  const end = offsetFromDomPoint(root, range.endContainer, range.endOffset);
  return start <= end ? { end, start } : { end: start, start: end };
}

function offsetFromDomPoint(root: Node, targetNode: Node, targetOffset: number): number {
  const normalizedPoint = normalizeDomPoint(root, targetNode, targetOffset);
  targetNode = normalizedPoint.node;
  targetOffset = normalizedPoint.offset;
  let found = false;

  function visit(node: Node): number {
    if (found) {
      return 0;
    }

    if (node === targetNode) {
      found = true;
      if (node.nodeType === Node.TEXT_NODE) {
        const text = node.textContent ?? "";
        return codePointOffsetFromCodeUnitOffset(text, Math.min(targetOffset, text.length));
      }

      if (node.nodeType === Node.ELEMENT_NODE) {
        const element = node as HTMLElement;
        const rawToken = element.dataset.rawToken;
        if (rawToken) {
          return targetOffset > 0 ? codePointLength(rawToken) : 0;
        }

        const childNodes = Array.from(node.childNodes);
        let sum = 0;
        for (let index = 0; index < Math.min(targetOffset, childNodes.length); index += 1) {
          sum += rawLength(childNodes[index]);
        }
        return sum;
      }
    }

    if (node.nodeType === Node.TEXT_NODE) {
      return codePointLength(node.textContent ?? "");
    }

    if (node.nodeType === Node.ELEMENT_NODE) {
      const element = node as HTMLElement;
      const rawToken = element.dataset.rawToken;
      if (rawToken) {
        return codePointLength(rawToken);
      }
      if (element.tagName === "BR") {
        return 1;
      }
    }

    let sum = 0;
    node.childNodes.forEach((child) => {
      if (!found) {
        sum += visit(child);
      }
    });
    return sum;
  }

  const total = visit(root);
  return found ? total : rawLength(root);
}

function normalizeDomPoint(
  root: Node,
  targetNode: Node,
  targetOffset: number
): { node: Node; offset: number } {
  const markupNode = findInlineMarkupAncestor(root, targetNode);
  if (!markupNode) {
    return { node: targetNode, offset: targetOffset };
  }

  return {
    node: markupNode,
    offset: isAtMarkupStart(markupNode, targetNode, targetOffset) ? 0 : 1,
  };
}

function findInlineMarkupAncestor(root: Node, node: Node): HTMLElement | null {
  let current: Node | null = node;

  while (current && current !== root) {
    if (current.nodeType === Node.ELEMENT_NODE) {
      const element = current as HTMLElement;
      if (element.dataset.rawToken) {
        return element;
      }
    }
    current = current.parentNode;
  }

  return null;
}

function isAtMarkupStart(markupNode: HTMLElement, targetNode: Node, targetOffset: number): boolean {
  let current: Node | null = targetNode;
  let offset = targetOffset;

  while (current && current !== markupNode) {
    if (current.nodeType === Node.TEXT_NODE) {
      if (offset !== 0) {
        return false;
      }
    } else if (offset !== 0) {
      return false;
    }

    if (current.previousSibling) {
      return false;
    }

    const parent: Node | null = current.parentNode;
    if (!parent) {
      return false;
    }
    offset = Array.prototype.indexOf.call(parent.childNodes, current);
    current = parent;
  }

  return offset === 0;
}

function rawLength(node: Node): number {
  if (node.nodeType === Node.TEXT_NODE) {
    return codePointLength(node.textContent ?? "");
  }

  if (node.nodeType !== Node.ELEMENT_NODE) {
    return 0;
  }

  const element = node as HTMLElement;
  const rawToken = element.dataset.rawToken;
  if (rawToken) {
    return codePointLength(rawToken);
  }

  if (element.tagName === "BR") {
    return 1;
  }

  let sum = 0;
  node.childNodes.forEach((child) => {
    sum += rawLength(child);
  });
  return sum;
}

type SegmentBoundary = {
  end: number;
  kind: "linebreak" | "text" | "token";
  node: Node;
  start: number;
};

function applySelection(root: HTMLDivElement, selection: RawSelectionRange) {
  const normalized = normalizeSelection(selection, rawLength(root));
  const startPoint = domPointFromOffset(root, normalized.start);
  const endPoint = domPointFromOffset(root, normalized.end);
  const range = document.createRange();
  range.setStart(startPoint.node, startPoint.offset);
  range.setEnd(endPoint.node, endPoint.offset);
  const domSelection = window.getSelection();
  if (!domSelection) {
    return;
  }
  domSelection.removeAllRanges();
  domSelection.addRange(range);
}

function domPointFromOffset(
  root: HTMLDivElement,
  rawOffset: number
): { node: Node; offset: number } {
  const boundaries = collectBoundaries(root);
  const totalLength = boundaries.length === 0 ? 0 : boundaries[boundaries.length - 1].end;
  const target = clamp(rawOffset, 0, totalLength);

  if (boundaries.length === 0) {
    return { node: root, offset: 0 };
  }

  for (const [index, boundary] of boundaries.entries()) {
    if (target <= boundary.start) {
      return pointBefore(boundary);
    }
    if (target < boundary.end) {
      if (boundary.kind === "text") {
        const text = boundary.node.textContent ?? "";
        return {
          node: boundary.node,
          offset: codeUnitOffsetFromCodePointOffset(text, target - boundary.start),
        };
      }
      return pointAfter(boundary);
    }
    if (target === boundary.end) {
      const nextBoundary = boundaries[index + 1];
      if (boundary.kind !== "text" && nextBoundary && nextBoundary.start === target) {
        return pointBefore(nextBoundary);
      }
      return pointAfter(boundary);
    }
  }

  return pointAfter(boundaries[boundaries.length - 1]);
}

function collectBoundaries(root: HTMLDivElement): SegmentBoundary[] {
  const boundaries: SegmentBoundary[] = [];
  let cursor = 0;

  function visit(node: Node) {
    if (node.nodeType === Node.TEXT_NODE) {
      const text = node.textContent ?? "";
      if (!text) {
        return;
      }
      const textLength = codePointLength(text);
      boundaries.push({
        end: cursor + textLength,
        kind: "text",
        node,
        start: cursor,
      });
      cursor += textLength;
      return;
    }

    if (node.nodeType !== Node.ELEMENT_NODE) {
      return;
    }

    const element = node as HTMLElement;
    const rawToken = element.dataset.rawToken;
    if (rawToken) {
      const tokenLength = codePointLength(rawToken);
      boundaries.push({
        end: cursor + tokenLength,
        kind: "token",
        node: element,
        start: cursor,
      });
      cursor += tokenLength;
      return;
    }

    if (element.tagName === "BR") {
      boundaries.push({
        end: cursor + 1,
        kind: "linebreak",
        node: element,
        start: cursor,
      });
      cursor += 1;
      return;
    }

    node.childNodes.forEach((child) => visit(child));
  }

  root.childNodes.forEach((child) => visit(child));
  return boundaries;
}

function pointBefore(boundary: SegmentBoundary): { node: Node; offset: number } {
  if (boundary.kind === "text") {
    return { node: boundary.node, offset: 0 };
  }
  return siblingPoint(boundary.node, 0);
}

function pointAfter(boundary: SegmentBoundary): { node: Node; offset: number } {
  if (boundary.kind === "text") {
    const text = boundary.node.textContent ?? "";
    return {
      node: boundary.node,
      offset: text.length,
    };
  }
  return siblingPoint(boundary.node, 1);
}

function siblingPoint(node: Node, delta: 0 | 1): { node: Node; offset: number } {
  const parent = node.parentNode;
  if (!parent) {
    return { node, offset: delta };
  }
  const siblings = Array.from(parent.childNodes);
  const index = siblings.indexOf(node as ChildNode);
  return {
    node: parent,
    offset: index < 0 ? 0 : index + delta,
  };
}

function replaceRange(
  currentValue: string,
  selection: RawSelectionRange,
  insertedText: string
): { selection: RawSelectionRange; value: string } {
  const nextValue =
    `${sliceByCodePoints(currentValue, 0, selection.start)}` +
    `${insertedText}${sliceByCodePoints(currentValue, selection.end)}`;
  const caret = selection.start + codePointLength(insertedText);
  return {
    selection: { end: caret, start: caret },
    value: nextValue,
  };
}

function normalizeSelection(selection: RawSelectionRange, max: number): RawSelectionRange {
  const start = clamp(selection.start, 0, max);
  const end = clamp(selection.end, 0, max);
  return start <= end ? { end, start } : { end: start, start: end };
}

function applySelectedChipState(
  root: HTMLDivElement,
  selection: RawSelectionRange,
  focused: boolean
) {
  const normalized = normalizeSelection(selection, rawLength(root));
  let cursor = 0;

  root.childNodes.forEach((child) => {
    const childLength = rawLength(child);

    if (child.nodeType === Node.ELEMENT_NODE) {
      const element = child as HTMLElement;
      const rawToken = element.dataset.rawToken;
      if (rawToken) {
        const selected =
          focused &&
          normalized.start !== normalized.end &&
          normalized.start < cursor + childLength &&
          normalized.end > cursor;
        if (selected) {
          element.dataset.inlineSelected = "true";
        } else {
          delete element.dataset.inlineSelected;
        }
      }
    }

    cursor += childLength;
  });
}

function escapeHtml(value: string): string {
  return value.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");
}

function escapeAttribute(value: string): string {
  return escapeHtml(value).replace(/"/g, "&quot;");
}

function toHexColor(value: string | null): string | null {
  if (!value) {
    return null;
  }
  const candidate = value.replace(/^#/, "").trim();
  if (/^[0-9a-fA-F]{6}$/.test(candidate)) {
    return `#${candidate.toUpperCase()}`;
  }
  if (/^[0-9a-fA-F]{8}$/.test(candidate)) {
    return `#${candidate.slice(0, 6).toUpperCase()}`;
  }
  return null;
}

function toCssColor(value: string | null): string | null {
  const hex = toHexColor(value);
  if (hex) {
    return hex;
  }
  if (!value) {
    return null;
  }
  const candidate = value.trim();
  if (!candidate) {
    return null;
  }
  if (typeof CSS !== "undefined" && typeof CSS.supports === "function") {
    if (CSS.supports("color", candidate)) {
      const normalized = candidate.toLowerCase();
      if (
        normalized !== "inherit" &&
        normalized !== "initial" &&
        normalized !== "unset" &&
        normalized !== "revert" &&
        normalized !== "revert-layer"
      ) {
        return candidate;
      }
    }
  }
  return null;
}
