import { buildInlineMarkupPair, type ParsedInlineMarkup } from "./inlineMarkup";
import { clamp, codePointLength, sliceByCodePoints } from "./unicodeOffsets";

export type RawSelectionRange = {
  end: number;
  start: number;
};

type SourceTagInsertionArgs = {
  allowPairWrap?: boolean;
  currentValue: string;
  isFocused: boolean;
  parsed: ParsedInlineMarkup;
  rawToken: string;
  selection: RawSelectionRange | null;
};

export type SourceTagInsertionResult = {
  insertedRawTokens: string[];
  selection: RawSelectionRange;
  value: string;
};

export function applySourceTagInsertion({
  allowPairWrap = false,
  currentValue,
  isFocused,
  parsed,
  rawToken,
  selection,
}: SourceTagInsertionArgs): SourceTagInsertionResult {
  const normalizedSelection =
    isFocused && selection
      ? normalizeSelection(currentValue, selection)
      : appendSelection(currentValue);

  if (!isFocused) {
    return insertCollapsed(currentValue, rawToken, normalizedSelection.start);
  }

  if (normalizedSelection.start === normalizedSelection.end) {
    return insertCollapsed(currentValue, rawToken, normalizedSelection.start);
  }

  if (parsed.shape === "self-closing") {
    return insertAtSelectionStart(currentValue, rawToken, normalizedSelection);
  }

  if (!allowPairWrap) {
    return insertAtSelectionStart(currentValue, rawToken, normalizedSelection);
  }

  const pair = buildInlineMarkupPair(parsed);
  if (!pair) {
    return insertAtSelectionStart(currentValue, rawToken, normalizedSelection);
  }

  const before = sliceByCodePoints(currentValue, 0, normalizedSelection.start);
  const middle = sliceByCodePoints(
    currentValue,
    normalizedSelection.start,
    normalizedSelection.end
  );
  const after = sliceByCodePoints(currentValue, normalizedSelection.end);
  const value = `${before}${pair.opening}${middle}${pair.closing}${after}`;
  const openingLength = codePointLength(pair.opening);

  return {
    insertedRawTokens: [pair.opening, pair.closing],
    selection: {
      end: normalizedSelection.end + openingLength,
      start: normalizedSelection.start + openingLength,
    },
    value,
  };
}

function appendSelection(currentValue: string): RawSelectionRange {
  const end = codePointLength(currentValue);
  return { end, start: end };
}

function normalizeSelection(currentValue: string, selection: RawSelectionRange): RawSelectionRange {
  const max = codePointLength(currentValue);
  const start = clamp(selection.start, 0, max);
  const end = clamp(selection.end, 0, max);
  return start <= end ? { end, start } : { end: start, start: end };
}

function insertCollapsed(
  currentValue: string,
  rawToken: string,
  offset: number
): SourceTagInsertionResult {
  const value = `${sliceByCodePoints(currentValue, 0, offset)}${rawToken}${sliceByCodePoints(currentValue, offset)}`;
  const caret = offset + codePointLength(rawToken);

  return {
    insertedRawTokens: [rawToken],
    selection: { end: caret, start: caret },
    value,
  };
}

function insertAtSelectionStart(
  currentValue: string,
  rawToken: string,
  selection: RawSelectionRange
): SourceTagInsertionResult {
  const value = `${sliceByCodePoints(currentValue, 0, selection.start)}${rawToken}${sliceByCodePoints(
    currentValue,
    selection.start
  )}`;
  const shift = codePointLength(rawToken);

  return {
    insertedRawTokens: [rawToken],
    selection: {
      end: selection.end + shift,
      start: selection.start + shift,
    },
    value,
  };
}
