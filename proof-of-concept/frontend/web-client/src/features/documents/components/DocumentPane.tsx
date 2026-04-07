import { useMemo } from "react";
import type { DocumentEditorBootstrap, DocumentSegmentSummary } from "../../../api/generated";
import { Icon, type IconName } from "../../../shared/components/Icon";
import { InlineMarkupChip } from "../../../shared/components/InlineMarkupChip";
import { splitModifierLabel } from "../../../shared/platform";
import { VirtualizedList } from "../../../shared/components/VirtualizedList";
import type { PageWindowResult } from "../../../shared/pagination/usePagedWindow";
import { tokenizeInlineMarkup } from "../../../shared/inline/inlineMarkup";
import type { DocumentSourceToken } from "../model/documentSourceTokens";
import { tokenizeDocumentSourceText } from "../model/documentSourceTokens";
import { SourceTokenCell } from "./SourceTokenCell";

type StatusTone = "muted" | "orange" | "primary" | "secondary" | "purple";

type StatusVisual = {
  icon: IconName;
  label: string;
  textClass: string;
  tone: StatusTone;
};

const DEFAULT_STATUS_VISUAL: StatusVisual = {
  icon: "circle",
  label: "New",
  textClass: "status-not-started",
  tone: "muted",
};

export function DocumentPane({
  bootstrap,
  documentInteractionBusy,
  error,
  isLoading,
  layoutVariant,
  onJoinNextRow,
  onSelectRow,
  onSplitRowToken,
  rowsWindow,
  selectedRowId,
}: {
  bootstrap: DocumentEditorBootstrap | null;
  documentInteractionBusy: boolean;
  error: string | null;
  isLoading: boolean;
  layoutVariant: "longform" | "traditional";
  onJoinNextRow: (row: DocumentSegmentSummary) => Promise<void>;
  onSelectRow: (row: DocumentSegmentSummary) => void;
  onSplitRowToken: (row: DocumentSegmentSummary, token: DocumentSourceToken) => Promise<void>;
  rowsWindow: PageWindowResult<DocumentSegmentSummary>;
  selectedRowId: string | null;
}) {
  if (isLoading) {
    return <div className="canvas-message">Loading document bootstrap...</div>;
  }

  if (error) {
    return <div className="canvas-message canvas-message--error">{error}</div>;
  }

  if (bootstrap == null || rowsWindow.total === 0) {
    return (
      <div className="canvas-message">
        No document rows available in the current bootstrap payload.
      </div>
    );
  }

  return layoutVariant === "longform" ? (
    <DocumentLongformPane
      busy={documentInteractionBusy}
      onJoinNextRow={onJoinNextRow}
      onSelectRow={onSelectRow}
      onSplitRowToken={onSplitRowToken}
      rowsWindow={rowsWindow}
      selectedRowId={selectedRowId}
    />
  ) : (
    <DocumentTraditionalPane
      busy={documentInteractionBusy}
      onJoinNextRow={onJoinNextRow}
      onSelectRow={onSelectRow}
      onSplitRowToken={onSplitRowToken}
      rowsWindow={rowsWindow}
      selectedRowId={selectedRowId}
    />
  );
}

function DocumentLongformPane({
  busy,
  onJoinNextRow,
  onSelectRow,
  onSplitRowToken,
  rowsWindow,
  selectedRowId,
}: {
  busy: boolean;
  onJoinNextRow: (row: DocumentSegmentSummary) => Promise<void>;
  onSelectRow: (row: DocumentSegmentSummary) => void;
  onSplitRowToken: (row: DocumentSegmentSummary, token: DocumentSourceToken) => Promise<void>;
  rowsWindow: PageWindowResult<DocumentSegmentSummary>;
  selectedRowId: string | null;
}) {
  return (
    <VirtualizedList
      className="editor-longform"
      count={rowsWindow.total}
      estimateSize={118}
      getItemKey={(row, index) => row?.segmentId ?? `document-row-${index}`}
      items={rowsWindow.items}
      onRangeChange={rowsWindow.loadMoreForIndex}
      renderItem={({ item, index }) =>
        item ? (
          <div className="editor-longform__item">
            <DocumentLongformRow
              active={item.segmentId === selectedRowId}
              busy={busy}
              onJoinNextRow={onJoinNextRow}
              onSelectRow={onSelectRow}
              onSplitRowToken={onSplitRowToken}
              row={item}
            />
          </div>
        ) : (
          <div className="editor-longform__item">
            <div
              className="editor-longform__row editor-longform__row--placeholder"
              data-index={index}
            />
          </div>
        )
      }
    />
  );
}

function DocumentTraditionalPane({
  busy,
  onJoinNextRow,
  onSelectRow,
  onSplitRowToken,
  rowsWindow,
  selectedRowId,
}: {
  busy: boolean;
  onJoinNextRow: (row: DocumentSegmentSummary) => Promise<void>;
  onSelectRow: (row: DocumentSegmentSummary) => void;
  onSplitRowToken: (row: DocumentSegmentSummary, token: DocumentSourceToken) => Promise<void>;
  rowsWindow: PageWindowResult<DocumentSegmentSummary>;
  selectedRowId: string | null;
}) {
  return (
    <div className="editor-grid editor-grid--document">
      <div className="editor-grid__header editor-grid__header--document">
        <div className="editor-grid__index-heading">ID</div>
        <div className="editor-grid__columns editor-grid__columns--two">
          <div className="editor-grid__heading">Source</div>
          <div className="editor-grid__heading">Target</div>
        </div>
      </div>
      <VirtualizedList
        className="editor-grid__viewport"
        count={rowsWindow.total}
        estimateSize={90}
        getItemKey={(row, index) => row?.segmentId ?? `document-grid-row-${index}`}
        items={rowsWindow.items}
        onRangeChange={rowsWindow.loadMoreForIndex}
        renderItem={({ item, index }) =>
          item ? (
            <DocumentTraditionalRow
              active={item.segmentId === selectedRowId}
              busy={busy}
              onJoinNextRow={onJoinNextRow}
              onSelectRow={onSelectRow}
              onSplitRowToken={onSplitRowToken}
              row={item}
            />
          ) : (
            <div className="editor-grid__row editor-grid__row--placeholder" data-index={index} />
          )
        }
      />
    </div>
  );
}

function DocumentLongformRow({
  active,
  busy,
  onJoinNextRow,
  onSelectRow,
  onSplitRowToken,
  row,
}: {
  active: boolean;
  busy: boolean;
  onJoinNextRow: (row: DocumentSegmentSummary) => Promise<void>;
  onSelectRow: (row: DocumentSegmentSummary) => void;
  onSplitRowToken: (row: DocumentSegmentSummary, token: DocumentSourceToken) => Promise<void>;
  row: DocumentSegmentSummary;
}) {
  const visual = statusVisual(row.status);
  const sourceTokens = useMemo(
    () => tokenizeDocumentSourceText(row.sourceText ?? ""),
    [row.sourceText]
  );

  return (
    <div
      aria-pressed={active}
      className={`editor-longform__row ${active ? "editor-longform__row--active active-segment" : "row-faded"}`}
      onClick={() => onSelectRow(row)}
      onKeyDown={(event) => handleRowKeyDown(event, () => onSelectRow(row))}
      role="button"
      tabIndex={0}
    >
      {active ? (
        <>
          <div className="segment-state-header">
            <span className="segment-id">{row.ordinal ?? "--"}</span>
            <span className="text-fg-dim">-</span>
            <span className={`segment-status ${visual.textClass}`}>{visual.label}</span>
            <span className="text-fg-dim">-</span>
            <span className="segment-string-id">{row.stringId ?? "No imported ID"}</span>
          </div>
          <div className="editor-longform__source">
            <SourceTokenCell
              busy={busy}
              onSelectRow={() => onSelectRow(row)}
              onSplit={(_, token) => void onSplitRowToken(row, token)}
              segmentId={row.segmentId ?? ""}
              sourceTokens={sourceTokens}
            />
          </div>
          <DocumentRowInteractionBar
            busy={busy}
            joinAllowedWithNext={row.joinAllowedWithNext ?? false}
            joinBlockedReason={row.joinBlockedReason ?? null}
            onJoinNext={() => void onJoinNextRow(row)}
          />
          <div className="editor-longform__target">
            <DocumentTargetFrame ordinal={row.ordinal ?? 0} />
          </div>
        </>
      ) : (
        <>
          <div className="editor-longform__index">{row.ordinal ?? "--"}</div>
          <div className="editor-longform__source">
            <InlineAwareText value={row.sourceText ?? ""} />
          </div>
        </>
      )}
    </div>
  );
}

function DocumentTraditionalRow({
  active,
  busy,
  onJoinNextRow,
  onSelectRow,
  onSplitRowToken,
  row,
}: {
  active: boolean;
  busy: boolean;
  onJoinNextRow: (row: DocumentSegmentSummary) => Promise<void>;
  onSelectRow: (row: DocumentSegmentSummary) => void;
  onSplitRowToken: (row: DocumentSegmentSummary, token: DocumentSourceToken) => Promise<void>;
  row: DocumentSegmentSummary;
}) {
  const visual = statusVisual(row.status);
  const sourceTokens = useMemo(
    () => tokenizeDocumentSourceText(row.sourceText ?? ""),
    [row.sourceText]
  );

  return (
    <div
      aria-pressed={active}
      className={`editor-grid__row ${active ? "editor-grid__row--active active-segment" : "row-faded-grid"}`}
      onClick={() => onSelectRow(row)}
      onKeyDown={(event) => handleRowKeyDown(event, () => onSelectRow(row))}
      role="button"
      tabIndex={0}
    >
      <div className="editor-grid__index editor-grid__index--status">
        <span className={`editor-grid__ordinal ${active ? "editor-grid__ordinal--active" : ""}`}>
          {row.ordinal ?? "--"}
        </span>
        <Icon
          className={`icon-xs editor-grid__status editor-grid__status--${visual.tone}`}
          name={visual.icon}
        />
      </div>
      <div className="editor-grid__body editor-grid__body--two">
        <div className="editor-grid__cell editor-grid__cell--source">
          {active ? (
            <SourceTokenCell
              busy={busy}
              onSelectRow={() => onSelectRow(row)}
              onSplit={(_, token) => void onSplitRowToken(row, token)}
              segmentId={row.segmentId ?? ""}
              sourceTokens={sourceTokens}
            />
          ) : (
            <InlineAwareText value={row.sourceText ?? ""} />
          )}
          {active ? (
            <>
              <span className="segment-string-id editor-grid__inline-id">
                {row.stringId ?? "No imported ID"}
              </span>
              <DocumentRowInteractionBar
                busy={busy}
                compact
                joinAllowedWithNext={row.joinAllowedWithNext ?? false}
                joinBlockedReason={row.joinBlockedReason ?? null}
                onJoinNext={() => void onJoinNextRow(row)}
              />
            </>
          ) : null}
        </div>
        <div className="editor-grid__cell editor-grid__cell--target">
          {active ? (
            <DocumentTargetFrame compact ordinal={row.ordinal ?? 0} />
          ) : (
            <div className="editor-grid__placeholder">Empty target...</div>
          )}
        </div>
      </div>
    </div>
  );
}

function DocumentTargetFrame({ compact = false, ordinal }: { compact?: boolean; ordinal: number }) {
  return (
    <div className="editor-target-frame">
      <textarea
        aria-label={`Read-only target scaffold for segment ${ordinal}`}
        className={`editor-target-frame__textarea textarea-autoexpand ${compact ? "editor-target-frame__textarea--compact" : ""}`}
        placeholder={compact ? "Type translation..." : "Enter translation..."}
        readOnly
        value=""
      />
      <div className="editor-target-frame__actions">
        <span className="editor-target-frame__hint">Ctrl+Enter</span>
        <button className="action-btn-minimal" type="button">
          <Icon className="icon-sm" name="content_copy" />
        </button>
        <button className="action-btn-minimal" type="button">
          <Icon className="icon-sm" name="library_books" />
        </button>
        <button className="action-btn-minimal" type="button">
          <Icon className="icon-sm" name="skip_next" />
        </button>
        <button className="action-btn-minimal action-primary" type="button">
          <Icon className="icon-sm" name="check_circle" />
        </button>
      </div>
    </div>
  );
}

function DocumentRowInteractionBar({
  busy,
  compact = false,
  joinAllowedWithNext,
  joinBlockedReason,
  onJoinNext,
}: {
  busy: boolean;
  compact?: boolean;
  joinAllowedWithNext: boolean;
  joinBlockedReason: string | null;
  onJoinNext: () => void;
}) {
  const splitHint = `${splitModifierLabel()}-click source tokens to split`;

  return (
    <div className={`document-row-actions ${compact ? "document-row-actions--compact" : ""}`}>
      <span className="document-row-actions__hint">{splitHint}</span>
      {joinAllowedWithNext ? (
        <button
          className="document-row-actions__button"
          disabled={busy}
          onClick={onJoinNext}
          type="button"
        >
          {busy ? "Joining…" : "Join next"}
        </button>
      ) : joinBlockedReason ? (
        <span className="document-row-actions__badge" title={joinBlockedReason}>
          {joinBlockedReason}
        </span>
      ) : null}
    </div>
  );
}

function InlineAwareText({ value }: { value: string }) {
  const parts = tokenizeInlineMarkup(value);
  if (parts.length === 0) {
    return <span className="inline-aware-text">{value}</span>;
  }

  return (
    <span className="inline-aware-text">
      {parts.map((part, index) =>
        part.type === "text" ? (
          <span key={`text:${index}`}>{part.value}</span>
        ) : (
          <InlineMarkupChip
            className="source-inline-chip source-inline-chip-static"
            key={`markup:${index}`}
            parsed={part.parsed}
            rawToken={part.value}
          />
        )
      )}
    </span>
  );
}

function statusVisual(status: string | undefined): StatusVisual {
  switch ((status ?? "").toUpperCase()) {
    case "CONFIRMED":
      return {
        icon: "check_circle",
        label: "Confirmed",
        textClass: "status-confirmed",
        tone: "secondary",
      };
    case "EDITED":
    case "DRAFT":
      return {
        icon: "edit",
        label: "Edited",
        textClass: "status-edited",
        tone: "orange",
      };
    case "PRETRANSLATED":
      return {
        icon: "bolt",
        label: "Pretranslated",
        textClass: "status-pretranslated",
        tone: "primary",
      };
    case "GENERATED":
      return {
        icon: "auto_awesome",
        label: "Generated",
        textClass: "status-generated",
        tone: "purple",
      };
    default:
      return DEFAULT_STATUS_VISUAL;
  }
}

function handleRowKeyDown(event: React.KeyboardEvent<HTMLElement>, onSelect: () => void) {
  if (event.key === "Enter" || event.key === " ") {
    event.preventDefault();
    onSelect();
  }
}
