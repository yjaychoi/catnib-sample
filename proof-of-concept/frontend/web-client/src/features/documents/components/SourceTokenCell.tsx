import type { MouseEvent } from "react";
import { InlineMarkupChip } from "../../../shared/components/InlineMarkupChip";
import {
  parseInlineMarkupToken,
  type ParsedInlineMarkup,
} from "../../../shared/inline/inlineMarkup";
import { isSplitModifierPressed, splitModifierLabel } from "../../../shared/platform";
import { isReinsertionSupportedSourceTag } from "../../../shared/inline/targetInlinePolicy";
import type { DocumentSourceToken } from "../model/documentSourceTokens";

type SourceTokenCellProps = {
  busy: boolean;
  onInsertTag?: (segmentId: string, token: DocumentSourceToken, parsed: ParsedInlineMarkup) => void;
  onSelectRow: () => void;
  onSplit: (segmentId: string, token: DocumentSourceToken) => void;
  segmentId: string;
  sourceTokens: DocumentSourceToken[];
  tagInsertionEnabled?: boolean;
};

export function SourceTokenCell({
  busy,
  onInsertTag,
  onSelectRow,
  onSplit,
  segmentId,
  sourceTokens,
  tagInsertionEnabled = false,
}: SourceTokenCellProps) {
  const modifierLabel = splitModifierLabel();

  return (
    <div className="source-token-cell">
      {sourceTokens.map((token, tokenIndex) => {
        const inlineMarkup = parseInlineMarkupToken(token.value);
        const insertionAllowed =
          tagInsertionEnabled && isReinsertionSupportedSourceTag(inlineMarkup);
        const canSplitAfterToken =
          tokenIndex < sourceTokens.length - 1 && token.value.trim().length > 0;
        const chipTitle = insertionAllowed
          ? `Click to insert into the same-row target. ${modifierLabel}-click to split after this tag.`
          : `${modifierLabel}-click to split after this tag.`;
        const textTitle = canSplitAfterToken
          ? `${modifierLabel}-click to split after this token.`
          : undefined;

        return (
          <span className="token-wrap" key={token.tokenId}>
            {inlineMarkup ? (
              <InlineMarkupChip
                className={
                  canSplitAfterToken
                    ? "source-inline-chip"
                    : "source-inline-chip source-inline-chip-static"
                }
                onClick={(event) =>
                  handleTokenClick({
                    busy,
                    canSplitAfterToken,
                    event,
                    inlineMarkup,
                    insertionAllowed,
                    onInsertTag,
                    onSelectRow,
                    onSplit,
                    segmentId,
                    token,
                  })
                }
                onMouseDown={(event) => {
                  if (!busy) {
                    event.preventDefault();
                  }
                }}
                parsed={inlineMarkup}
                rawToken={token.value}
                title={chipTitle}
              />
            ) : (
              <span
                className="token-text"
                onClick={(event) =>
                  handleTokenClick({
                    busy,
                    canSplitAfterToken,
                    event,
                    inlineMarkup: null,
                    insertionAllowed: false,
                    onInsertTag,
                    onSelectRow,
                    onSplit,
                    segmentId,
                    token,
                  })
                }
                title={textTitle}
              >
                {token.value}
              </span>
            )}
          </span>
        );
      })}
    </div>
  );
}

type HandleTokenClickArgs = {
  busy: boolean;
  canSplitAfterToken: boolean;
  event: MouseEvent<HTMLElement>;
  inlineMarkup: ParsedInlineMarkup | null;
  insertionAllowed: boolean;
  onInsertTag?: (segmentId: string, token: DocumentSourceToken, parsed: ParsedInlineMarkup) => void;
  onSelectRow: () => void;
  onSplit: (segmentId: string, token: DocumentSourceToken) => void;
  segmentId: string;
  token: DocumentSourceToken;
};

function handleTokenClick({
  busy,
  canSplitAfterToken,
  event,
  inlineMarkup,
  insertionAllowed,
  onInsertTag,
  onSelectRow,
  onSplit,
  segmentId,
  token,
}: HandleTokenClickArgs) {
  if (busy) {
    event.stopPropagation();
    return;
  }

  if (isSplitModifierPressed(event)) {
    if (!canSplitAfterToken) {
      event.stopPropagation();
      return;
    }
    event.preventDefault();
    event.stopPropagation();
    onSplit(segmentId, token);
    return;
  }

  if (!inlineMarkup) {
    return;
  }

  event.preventDefault();
  event.stopPropagation();
  onSelectRow();
  if (insertionAllowed && onInsertTag) {
    onInsertTag(segmentId, token, inlineMarkup);
  }
}
