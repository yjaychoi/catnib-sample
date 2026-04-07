import { tokenizeInlineMarkup } from "../../../shared/inline/inlineMarkup";
import {
  codePointLength,
  codePointOffsetFromCodeUnitOffset,
} from "../../../shared/inline/unicodeOffsets";

export type DocumentSourceToken = {
  endOffset: number;
  startOffset: number;
  tokenId: string;
  value: string;
};

export function tokenId(startOffset: number, endOffset: number): string {
  return `tok:${startOffset}:${endOffset}`;
}

export function tokenizeDocumentSourceText(value: string): DocumentSourceToken[] {
  if (!value) {
    return [];
  }

  const parts = tokenizeInlineMarkup(value);
  const tokens: DocumentSourceToken[] = [];
  let baseOffset = 0;

  for (const part of parts) {
    if (part.type === "markup") {
      const length = codePointLength(part.value);
      tokens.push({
        endOffset: baseOffset + length,
        startOffset: baseOffset,
        tokenId: tokenId(baseOffset, baseOffset + length),
        value: part.value,
      });
      baseOffset += length;
      continue;
    }

    tokens.push(...tokenizePlainSlice(part.value, baseOffset));
    baseOffset += codePointLength(part.value);
  }

  return tokens;
}

function tokenizePlainSlice(value: string, baseOffset: number): DocumentSourceToken[] {
  if (!value) {
    return [];
  }

  const tokens: DocumentSourceToken[] = [];
  let cursor = 0;

  while (cursor < value.length) {
    let tokenStart = cursor;
    while (cursor < value.length && isWhitespace(value.codePointAt(cursor))) {
      cursor += charCount(value.codePointAt(cursor));
    }
    if (tokenStart !== cursor) {
      tokens.push(buildToken(value, tokenStart, cursor, baseOffset));
    }
    if (cursor >= value.length) {
      break;
    }

    tokenStart = cursor;
    while (cursor < value.length && !isWhitespace(value.codePointAt(cursor))) {
      cursor += charCount(value.codePointAt(cursor));
    }
    while (cursor < value.length && isWhitespace(value.codePointAt(cursor))) {
      cursor += charCount(value.codePointAt(cursor));
    }
    tokens.push(buildToken(value, tokenStart, cursor, baseOffset));
  }

  return tokens;
}

function buildToken(
  value: string,
  startCodeUnit: number,
  endCodeUnit: number,
  baseOffset: number
): DocumentSourceToken {
  const startOffset = baseOffset + codePointOffsetFromCodeUnitOffset(value, startCodeUnit);
  const endOffset = baseOffset + codePointOffsetFromCodeUnitOffset(value, endCodeUnit);
  return {
    endOffset,
    startOffset,
    tokenId: tokenId(startOffset, endOffset),
    value: value.slice(startCodeUnit, endCodeUnit),
  };
}

function charCount(codePoint: number | undefined): number {
  if (codePoint == null) {
    return 0;
  }
  return codePoint > 0xffff ? 2 : 1;
}

function isWhitespace(codePoint: number | undefined): boolean {
  if (codePoint == null) {
    return false;
  }
  return /\s/u.test(String.fromCodePoint(codePoint));
}
