import {
  buildInlineMarkupPair,
  parseInlineMarkupToken,
  tokenizeInlineMarkup,
  type ParsedInlineMarkup,
} from "./inlineMarkup";

export type ClassifiedTargetInlinePart =
  | { type: "text"; value: string }
  | {
      parsed: ParsedInlineMarkup;
      tone: "neutral" | "semantic";
      type: "markup";
      value: string;
    };

export function isReinsertionSupportedSourceTag(
  parsed: ParsedInlineMarkup | null
): parsed is ParsedInlineMarkup {
  if (!parsed) {
    return false;
  }
  if (parsed.kind === "ph") {
    return parsed.shape === "self-closing";
  }
  if (parsed.kind === "fmt") {
    return parsed.shape === "opening" || parsed.shape === "closing";
  }
  return false;
}

export function buildVisibleSupportedRawTokenCounts(
  sourceTokens: ReadonlyArray<{ value: string }>
): ReadonlyMap<string, number> {
  const counts = new Map<string, number>();
  for (const token of sourceTokens) {
    const parsed = parseInlineMarkupToken(token.value);
    if (!isReinsertionSupportedSourceTag(parsed)) {
      continue;
    }
    counts.set(token.value, (counts.get(token.value) ?? 0) + 1);
  }
  return counts;
}

export function canWrapWithVisibleFmtPair(
  parsed: ParsedInlineMarkup,
  visibleRawTokenCounts: ReadonlyMap<string, number>
): boolean {
  if (parsed.kind !== "fmt" || parsed.shape === "self-closing") {
    return false;
  }

  const pair = buildInlineMarkupPair(parsed);
  if (!pair) {
    return false;
  }

  return (
    (visibleRawTokenCounts.get(pair.opening) ?? 0) > 0 &&
    (visibleRawTokenCounts.get(pair.closing) ?? 0) > 0
  );
}

export function countRecognizedRawTokens(value: string): ReadonlyMap<string, number> {
  const counts = new Map<string, number>();
  for (const part of tokenizeInlineMarkup(value)) {
    if (part.type !== "markup") {
      continue;
    }
    counts.set(part.value, (counts.get(part.value) ?? 0) + 1);
  }
  return counts;
}

export function findExceededInsertedRawToken(
  currentValue: string,
  insertedRawTokens: readonly string[],
  allowedRawTokenCounts: ReadonlyMap<string, number>
): { allowedCount: number; rawToken: string; usedCount: number } | null {
  if (insertedRawTokens.length === 0) {
    return null;
  }

  const nextCounts = new Map(countRecognizedRawTokens(currentValue));
  for (const rawToken of insertedRawTokens) {
    const nextCount = (nextCounts.get(rawToken) ?? 0) + 1;
    nextCounts.set(rawToken, nextCount);
    const allowedCount = allowedRawTokenCounts.get(rawToken) ?? 0;
    if (nextCount > allowedCount) {
      return {
        allowedCount,
        rawToken,
        usedCount: nextCount,
      };
    }
  }

  return null;
}

export function classifyTargetInlineParts(
  value: string,
  allowedRawTokenCounts?: ReadonlyMap<string, number>
): ClassifiedTargetInlinePart[] {
  const parts: ClassifiedTargetInlinePart[] = [];
  const remainingRawTokenCounts = new Map(allowedRawTokenCounts ?? []);

  for (const part of tokenizeInlineMarkup(value)) {
    if (part.type === "markup") {
      const available = remainingRawTokenCounts.get(part.value) ?? 0;
      if (available > 0) {
        remainingRawTokenCounts.set(part.value, available - 1);
        parts.push({
          parsed: part.parsed,
          tone: "semantic",
          type: "markup",
          value: part.value,
        });
        continue;
      }

      parts.push({
        parsed: part.parsed,
        tone: "neutral",
        type: "markup",
        value: part.value,
      });
      continue;
    }

    if (!part.value) {
      continue;
    }

    const previous = parts.at(-1);
    if (previous?.type === "text") {
      previous.value += part.value;
    } else {
      parts.push({ type: "text", value: part.value });
    }
  }

  return parts;
}
