import {
  useEffect,
  type ForwardedRef,
  forwardRef,
  useImperativeHandle,
  useMemo,
  useRef,
  useState,
} from "react";
import type {
  DocumentEditorBootstrap,
  DocumentSegmentSummary,
  TranslationStepDetail,
  TranslationStepRowSummary,
} from "../../../api/generated";
import { Icon, type IconName } from "../../../shared/components/Icon";
import { InlineMarkupChip } from "../../../shared/components/InlineMarkupChip";
import {
  TargetInlineEditor,
  type TargetInlineEditorHandle,
} from "../../../shared/components/TargetInlineEditor";
import { useHotkeyActionLabel } from "../../../shared/hotkeys/hotkeys";
import {
  buildVisibleSupportedRawTokenCounts,
  canWrapWithVisibleFmtPair,
  classifyTargetInlineParts,
  findExceededInsertedRawToken,
} from "../../../shared/inline/targetInlinePolicy";
import type { PageWindowResult } from "../../../shared/pagination/usePagedWindow";
import { VirtualizedList } from "../../../shared/components/VirtualizedList";
import { splitModifierLabel } from "../../../shared/platform";
import {
  applySourceTagInsertion,
  type RawSelectionRange,
} from "../../../shared/inline/targetInlineEditing";
import {
  tokenizeInlineMarkup,
  type ParsedInlineMarkup,
} from "../../../shared/inline/inlineMarkup";
import { codePointLength } from "../../../shared/inline/unicodeOffsets";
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

type DocumentWorkflowRow = {
  fmtReinsertionCapable: boolean;
  joinAllowedWithNext: boolean;
  joinBlockedReason: string | null;
  ordinal: number;
  segmentId: string;
  sourceChanged: boolean;
  sourceText: string;
  status: string | undefined;
  stringId: string;
  targetText: string;
  /** Text typed here that the server has not accepted yet. */
  unsavedText: string | undefined;
};

type DocumentTargetFrameHandle = {
  insertSourceTag: (token: DocumentSourceToken, parsed: ParsedInlineMarkup) => void;
};

const DEFAULT_STATUS_VISUAL: StatusVisual = {
  icon: "circle",
  label: "Not Started",
  textClass: "status-not-started",
  tone: "muted",
};

export function DocumentPane({
  bootstrap,
  documentInteractionBusy,
  error,
  isLoading,
  layoutVariant,
  onConfirmTranslationStepRow,
  onJoinNextRow,
  onSelectRow,
  onSplitRowToken,
  onUpdateTranslationStepDraft,
  rowsWindow,
  selectedRowId,
  stepDetail,
  stepEditingEnabled,
  stepError,
  stepLoading,
  stepRowsBySegmentId,
  stepWorkflowBusy,
}: {
  bootstrap: DocumentEditorBootstrap | null;
  documentInteractionBusy: boolean;
  error: string | null;
  isLoading: boolean;
  layoutVariant: "longform" | "traditional";
  onConfirmTranslationStepRow: (
    segmentId: string,
    targetText: string,
    nextSegmentId?: string | null
  ) => Promise<void>;
  onJoinNextRow: (row: DocumentSegmentSummary) => Promise<void>;
  onSelectRow: (row: DocumentSegmentSummary) => void;
  onSplitRowToken: (row: DocumentSegmentSummary, token: DocumentSourceToken) => Promise<void>;
  onUpdateTranslationStepDraft: (segmentId: string, targetText: string) => Promise<void>;
  rowsWindow: PageWindowResult<DocumentSegmentSummary>;
  selectedRowId: string | null;
  stepDetail: TranslationStepDetail | null;
  stepEditingEnabled: boolean;
  stepError: string | null;
  stepLoading: boolean;
  stepRowsBySegmentId: ReadonlyMap<string, TranslationStepRowSummary>;
  stepWorkflowBusy: boolean;
}) {
  const busy = documentInteractionBusy || stepWorkflowBusy;
  const [advanceFocusRequest, setAdvanceFocusRequest] = useState<{
    segmentId: string;
    token: number;
  } | null>(null);
  // Rows unmount their editor when another row is selected, so text whose save failed lives here.
  const [unsavedTexts, setUnsavedTexts] = useState<ReadonlyMap<string, string>>(new Map());
  const stepId = stepDetail?.step?.stepId ?? "";
  const unsavedKey = (segmentId: string) => `${stepId}:${segmentId}`;

  async function keepUntilSaved(segmentId: string, text: string, save: () => Promise<void>) {
    const key = unsavedKey(segmentId);
    setUnsavedTexts((current) => new Map(current).set(key, text));
    await save();
    setUnsavedTexts((current) => {
      if (current.get(key) !== text) {
        return current;
      }
      const next = new Map(current);
      next.delete(key);
      return next;
    });
  }

  const saveDraft = (segmentId: string, targetText: string) =>
    keepUntilSaved(segmentId, targetText, () =>
      onUpdateTranslationStepDraft(segmentId, targetText)
    );
  const confirmRow = (segmentId: string, targetText: string, nextSegmentId?: string | null) =>
    keepUntilSaved(segmentId, targetText, () =>
      onConfirmTranslationStepRow(segmentId, targetText, nextSegmentId)
    );
  const resolveRow = (item: DocumentSegmentSummary) =>
    resolveDocumentWorkflowRow(
      item,
      stepRowsBySegmentId.get(item.segmentId ?? ""),
      unsavedTexts.get(unsavedKey(item.segmentId ?? ""))
    );

  if (isLoading) {
    return <div className="canvas-message">Loading document bootstrap...</div>;
  }

  if (error) {
    return <div className="canvas-message canvas-message--error">{error}</div>;
  }

  if (stepLoading && stepDetail == null && stepRowsBySegmentId.size === 0) {
    return <div className="canvas-message">Loading translation step...</div>;
  }

  if (stepError) {
    return <div className="canvas-message canvas-message--error">{stepError}</div>;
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
      busy={busy}
      onConfirmTranslationStepRow={confirmRow}
      onRequestAdvanceFocus={(segmentId) =>
        setAdvanceFocusRequest((current) => ({
          segmentId,
          token: (current?.token ?? 0) + 1,
        }))
      }
      onJoinNextRow={onJoinNextRow}
      onSelectRow={onSelectRow}
      onSplitRowToken={onSplitRowToken}
      onUpdateTranslationStepDraft={saveDraft}
      rowsWindow={rowsWindow}
      selectedRowId={selectedRowId}
      stepEditingEnabled={stepEditingEnabled}
      resolveRow={resolveRow}
      advanceFocusRequest={advanceFocusRequest}
      clearAdvanceFocusRequest={() => setAdvanceFocusRequest(null)}
    />
  ) : (
    <DocumentTraditionalPane
      busy={busy}
      onConfirmTranslationStepRow={confirmRow}
      onRequestAdvanceFocus={(segmentId) =>
        setAdvanceFocusRequest((current) => ({
          segmentId,
          token: (current?.token ?? 0) + 1,
        }))
      }
      onJoinNextRow={onJoinNextRow}
      onSelectRow={onSelectRow}
      onSplitRowToken={onSplitRowToken}
      onUpdateTranslationStepDraft={saveDraft}
      rowsWindow={rowsWindow}
      selectedRowId={selectedRowId}
      stepEditingEnabled={stepEditingEnabled}
      resolveRow={resolveRow}
      advanceFocusRequest={advanceFocusRequest}
      clearAdvanceFocusRequest={() => setAdvanceFocusRequest(null)}
    />
  );
}

function DocumentLongformPane({
  advanceFocusRequest,
  busy,
  clearAdvanceFocusRequest,
  onConfirmTranslationStepRow,
  onRequestAdvanceFocus,
  onJoinNextRow,
  onSelectRow,
  onSplitRowToken,
  onUpdateTranslationStepDraft,
  resolveRow,
  rowsWindow,
  selectedRowId,
  stepEditingEnabled,
}: {
  advanceFocusRequest: { segmentId: string; token: number } | null;
  busy: boolean;
  clearAdvanceFocusRequest: () => void;
  onConfirmTranslationStepRow: (
    segmentId: string,
    targetText: string,
    nextSegmentId?: string | null
  ) => Promise<void>;
  onRequestAdvanceFocus: (segmentId: string) => void;
  onJoinNextRow: (row: DocumentSegmentSummary) => Promise<void>;
  onSelectRow: (row: DocumentSegmentSummary) => void;
  onSplitRowToken: (row: DocumentSegmentSummary, token: DocumentSourceToken) => Promise<void>;
  onUpdateTranslationStepDraft: (segmentId: string, targetText: string) => Promise<void>;
  resolveRow: (item: DocumentSegmentSummary) => DocumentWorkflowRow;
  rowsWindow: PageWindowResult<DocumentSegmentSummary>;
  selectedRowId: string | null;
  stepEditingEnabled: boolean;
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
              nextSegmentId={nextDocumentRowId(rowsWindow.items, item.segmentId ?? null)}
              advanceFocusToken={
                advanceFocusRequest?.segmentId === item.segmentId
                  ? (advanceFocusRequest?.token ?? null)
                  : null
              }
              onAdvanceFocusApplied={clearAdvanceFocusRequest}
              onConfirmTranslationStepRow={onConfirmTranslationStepRow}
              onRequestAdvanceFocus={onRequestAdvanceFocus}
              onJoinNextRow={onJoinNextRow}
              onSelectRow={onSelectRow}
              onSplitRowToken={onSplitRowToken}
              onUpdateTranslationStepDraft={onUpdateTranslationStepDraft}
              row={resolveRow(item)}
              stepEditingEnabled={stepEditingEnabled}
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
  advanceFocusRequest,
  busy,
  clearAdvanceFocusRequest,
  onConfirmTranslationStepRow,
  onRequestAdvanceFocus,
  onJoinNextRow,
  onSelectRow,
  onSplitRowToken,
  onUpdateTranslationStepDraft,
  resolveRow,
  rowsWindow,
  selectedRowId,
  stepEditingEnabled,
}: {
  advanceFocusRequest: { segmentId: string; token: number } | null;
  busy: boolean;
  clearAdvanceFocusRequest: () => void;
  onConfirmTranslationStepRow: (
    segmentId: string,
    targetText: string,
    nextSegmentId?: string | null
  ) => Promise<void>;
  onRequestAdvanceFocus: (segmentId: string) => void;
  onJoinNextRow: (row: DocumentSegmentSummary) => Promise<void>;
  onSelectRow: (row: DocumentSegmentSummary) => void;
  onSplitRowToken: (row: DocumentSegmentSummary, token: DocumentSourceToken) => Promise<void>;
  onUpdateTranslationStepDraft: (segmentId: string, targetText: string) => Promise<void>;
  resolveRow: (item: DocumentSegmentSummary) => DocumentWorkflowRow;
  rowsWindow: PageWindowResult<DocumentSegmentSummary>;
  selectedRowId: string | null;
  stepEditingEnabled: boolean;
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
              nextSegmentId={nextDocumentRowId(rowsWindow.items, item.segmentId ?? null)}
              advanceFocusToken={
                advanceFocusRequest?.segmentId === item.segmentId
                  ? (advanceFocusRequest?.token ?? null)
                  : null
              }
              onAdvanceFocusApplied={clearAdvanceFocusRequest}
              onConfirmTranslationStepRow={onConfirmTranslationStepRow}
              onRequestAdvanceFocus={onRequestAdvanceFocus}
              onJoinNextRow={onJoinNextRow}
              onSelectRow={onSelectRow}
              onSplitRowToken={onSplitRowToken}
              onUpdateTranslationStepDraft={onUpdateTranslationStepDraft}
              row={resolveRow(item)}
              stepEditingEnabled={stepEditingEnabled}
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
  advanceFocusToken,
  busy,
  nextSegmentId,
  onAdvanceFocusApplied,
  onConfirmTranslationStepRow,
  onRequestAdvanceFocus,
  onJoinNextRow,
  onSelectRow,
  onSplitRowToken,
  onUpdateTranslationStepDraft,
  row,
  stepEditingEnabled,
}: {
  active: boolean;
  advanceFocusToken: number | null;
  busy: boolean;
  nextSegmentId: string | null;
  onAdvanceFocusApplied: () => void;
  onConfirmTranslationStepRow: (
    segmentId: string,
    targetText: string,
    nextSegmentId?: string | null
  ) => Promise<void>;
  onRequestAdvanceFocus: (segmentId: string) => void;
  onJoinNextRow: (row: DocumentSegmentSummary) => Promise<void>;
  onSelectRow: (row: DocumentSegmentSummary) => void;
  onSplitRowToken: (row: DocumentSegmentSummary, token: DocumentSourceToken) => Promise<void>;
  onUpdateTranslationStepDraft: (segmentId: string, targetText: string) => Promise<void>;
  row: DocumentWorkflowRow;
  stepEditingEnabled: boolean;
}) {
  const visual = statusVisual(row);
  const sourceTokens = useMemo(() => tokenizeDocumentSourceText(row.sourceText), [row.sourceText]);
  const visibleRawTokenCounts = useMemo(
    () => buildVisibleSupportedRawTokenCounts(sourceTokens),
    [sourceTokens]
  );
  const canEditRow = stepEditingEnabled;
  const shownTarget = row.unsavedText ?? row.targetText;
  const targetFrameRef = useRef<DocumentTargetFrameHandle | null>(null);

  return (
    <div
      aria-pressed={active}
      className={`editor-longform__row ${active ? "editor-longform__row--active active-segment" : "row-faded"}`}
      onClick={() => onSelectRow(toDocumentSegmentSummary(row))}
      onKeyDown={(event) =>
        handleRowKeyDown(event, () => onSelectRow(toDocumentSegmentSummary(row)))
      }
      role="button"
      tabIndex={0}
    >
      {active ? (
        <>
          <div className="segment-state-header">
            <span className="segment-id">{row.ordinal}</span>
            <span className="text-fg-dim">-</span>
            <span className={`segment-status ${visual.textClass}`}>{visual.label}</span>
            <span className="text-fg-dim">-</span>
            <span className="segment-string-id">{row.stringId}</span>
          </div>
          <div className="editor-longform__source">
            <SourceTokenCell
              busy={busy}
              onInsertTag={
                canEditRow
                  ? (_, token, parsed) => targetFrameRef.current?.insertSourceTag(token, parsed)
                  : undefined
              }
              onSelectRow={() => onSelectRow(toDocumentSegmentSummary(row))}
              onSplit={(_, token) => void onSplitRowToken(toDocumentSegmentSummary(row), token)}
              segmentId={row.segmentId}
              sourceTokens={sourceTokens}
              tagInsertionEnabled={canEditRow}
            />
          </div>
          <DocumentRowInteractionBar
            busy={busy}
            joinAllowedWithNext={row.joinAllowedWithNext}
            joinBlockedReason={row.joinBlockedReason}
            sourceChanged={row.sourceChanged}
            onJoinNext={() => void onJoinNextRow(toDocumentSegmentSummary(row))}
          />
          <div className="editor-longform__target">
            <DocumentTargetFrame
              compact={false}
              editingEnabled={canEditRow}
              key={row.segmentId}
              nextSegmentId={nextSegmentId}
              advanceFocusToken={advanceFocusToken}
              onAdvanceFocusApplied={onAdvanceFocusApplied}
              onConfirmTranslationStepRow={onConfirmTranslationStepRow}
              onRequestAdvanceFocus={onRequestAdvanceFocus}
              onUpdateTranslationStepDraft={onUpdateTranslationStepDraft}
              ordinal={row.ordinal}
              ref={targetFrameRef}
              sourceText={row.sourceText}
              sourceTokens={sourceTokens}
              targetText={row.targetText}
              translationRow={row}
            />
          </div>
        </>
      ) : (
        <>
          <div className="editor-longform__index">{row.ordinal}</div>
          <div className="editor-longform__source">
            <InlineAwareText value={row.sourceText} />
          </div>
          {shownTarget ? (
            <div className="editor-longform__plain-target">
              <InlineAwareText
                allowedRawTokenCounts={visibleRawTokenCounts}
                muted
                value={shownTarget}
              />
            </div>
          ) : null}
        </>
      )}
    </div>
  );
}

function DocumentTraditionalRow({
  active,
  advanceFocusToken,
  busy,
  nextSegmentId,
  onAdvanceFocusApplied,
  onConfirmTranslationStepRow,
  onRequestAdvanceFocus,
  onJoinNextRow,
  onSelectRow,
  onSplitRowToken,
  onUpdateTranslationStepDraft,
  row,
  stepEditingEnabled,
}: {
  active: boolean;
  advanceFocusToken: number | null;
  busy: boolean;
  nextSegmentId: string | null;
  onAdvanceFocusApplied: () => void;
  onConfirmTranslationStepRow: (
    segmentId: string,
    targetText: string,
    nextSegmentId?: string | null
  ) => Promise<void>;
  onRequestAdvanceFocus: (segmentId: string) => void;
  onJoinNextRow: (row: DocumentSegmentSummary) => Promise<void>;
  onSelectRow: (row: DocumentSegmentSummary) => void;
  onSplitRowToken: (row: DocumentSegmentSummary, token: DocumentSourceToken) => Promise<void>;
  onUpdateTranslationStepDraft: (segmentId: string, targetText: string) => Promise<void>;
  row: DocumentWorkflowRow;
  stepEditingEnabled: boolean;
}) {
  const visual = statusVisual(row);
  const sourceTokens = useMemo(() => tokenizeDocumentSourceText(row.sourceText), [row.sourceText]);
  const visibleRawTokenCounts = useMemo(
    () => buildVisibleSupportedRawTokenCounts(sourceTokens),
    [sourceTokens]
  );
  const canEditRow = stepEditingEnabled;
  const shownTarget = row.unsavedText ?? row.targetText;
  const targetFrameRef = useRef<DocumentTargetFrameHandle | null>(null);

  return (
    <div
      aria-pressed={active}
      className={`editor-grid__row ${active ? "editor-grid__row--active active-segment" : "row-faded-grid"}`}
      onClick={() => onSelectRow(toDocumentSegmentSummary(row))}
      onKeyDown={(event) =>
        handleRowKeyDown(event, () => onSelectRow(toDocumentSegmentSummary(row)))
      }
      role="button"
      tabIndex={0}
    >
      <div className="editor-grid__index editor-grid__index--status">
        <span className={`editor-grid__ordinal ${active ? "editor-grid__ordinal--active" : ""}`}>
          {row.ordinal}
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
              onInsertTag={
                canEditRow
                  ? (_, token, parsed) => targetFrameRef.current?.insertSourceTag(token, parsed)
                  : undefined
              }
              onSelectRow={() => onSelectRow(toDocumentSegmentSummary(row))}
              onSplit={(_, token) => void onSplitRowToken(toDocumentSegmentSummary(row), token)}
              segmentId={row.segmentId}
              sourceTokens={sourceTokens}
              tagInsertionEnabled={canEditRow}
            />
          ) : (
            <InlineAwareText value={row.sourceText} />
          )}
          {active ? (
            <>
              <span className="segment-string-id editor-grid__inline-id">{row.stringId}</span>
              <DocumentRowInteractionBar
                busy={busy}
                compact
                joinAllowedWithNext={row.joinAllowedWithNext}
                joinBlockedReason={row.joinBlockedReason}
                sourceChanged={row.sourceChanged}
                onJoinNext={() => void onJoinNextRow(toDocumentSegmentSummary(row))}
              />
            </>
          ) : null}
        </div>
        <div className="editor-grid__cell editor-grid__cell--target">
          {active ? (
            <DocumentTargetFrame
              compact
              editingEnabled={canEditRow}
              key={row.segmentId}
              nextSegmentId={nextSegmentId}
              advanceFocusToken={advanceFocusToken}
              onAdvanceFocusApplied={onAdvanceFocusApplied}
              onConfirmTranslationStepRow={onConfirmTranslationStepRow}
              onRequestAdvanceFocus={onRequestAdvanceFocus}
              onUpdateTranslationStepDraft={onUpdateTranslationStepDraft}
              ordinal={row.ordinal}
              ref={targetFrameRef}
              sourceText={row.sourceText}
              sourceTokens={sourceTokens}
              targetText={row.targetText}
              translationRow={row}
            />
          ) : shownTarget ? (
            <InlineAwareText allowedRawTokenCounts={visibleRawTokenCounts} value={shownTarget} />
          ) : (
            <div className="editor-grid__placeholder">Empty target...</div>
          )}
        </div>
      </div>
    </div>
  );
}

const DocumentTargetFrame = forwardRef(function DocumentTargetFrame(
  {
    advanceFocusToken,
    compact = false,
    editingEnabled,
    nextSegmentId,
    onAdvanceFocusApplied,
    onConfirmTranslationStepRow,
    onRequestAdvanceFocus,
    onUpdateTranslationStepDraft,
    ordinal,
    sourceText,
    sourceTokens,
    targetText,
    translationRow,
  }: {
    advanceFocusToken: number | null;
    compact?: boolean;
    editingEnabled: boolean;
    nextSegmentId: string | null;
    onAdvanceFocusApplied: () => void;
    onConfirmTranslationStepRow: (
      segmentId: string,
      targetText: string,
      nextSegmentId?: string | null
    ) => Promise<void>;
    onRequestAdvanceFocus: (segmentId: string) => void;
    onUpdateTranslationStepDraft: (segmentId: string, targetText: string) => Promise<void>;
    ordinal: number;
    sourceText: string;
    sourceTokens: DocumentSourceToken[];
    targetText: string;
    translationRow: DocumentWorkflowRow;
  },
  ref: ForwardedRef<DocumentTargetFrameHandle>
) {
  const editorRef = useRef<TargetInlineEditorHandle | null>(null);
  const [draft, setDraft] = useState(translationRow.unsavedText ?? targetText);
  const [serverText, setServerText] = useState(targetText);
  if (targetText !== serverText) {
    // Take over text that changed elsewhere, but never replace what is being typed here.
    setServerText(targetText);
    if (draft === serverText) {
      setDraft(targetText);
    }
  }
  const persistedDraftRef = useRef(targetText);
  useEffect(() => {
    persistedDraftRef.current = targetText;
  }, [targetText]);
  const selectionRef = useRef<RawSelectionRange>({ end: 0, start: 0 });
  const focusedRef = useRef(false);
  const confirmShortcutLabel = useHotkeyActionLabel("document.confirmAndMoveNext");
  const visibleRawTokenCounts = useMemo(
    () => buildVisibleSupportedRawTokenCounts(sourceTokens),
    [sourceTokens]
  );

  useEffect(() => {
    if (advanceFocusToken == null || !editingEnabled) {
      return;
    }
    const handle = requestAnimationFrame(() => {
      const currentValue = editorRef.current?.readValue() ?? draft;
      const end = codePointLength(currentValue);
      editorRef.current?.focusSelection({ end, start: end });
      onAdvanceFocusApplied();
    });
    return () => cancelAnimationFrame(handle);
  }, [advanceFocusToken, draft, editingEnabled, onAdvanceFocusApplied]);

  /**
   * Marks the text as saved before the request finishes, so losing focus while a confirmation is
   * in flight does not send a draft that undoes it. A failed save counts as unsaved again, and the
   * workbench shows the reason.
   */
  async function saveOnce(nextValue: string, save: () => Promise<void>): Promise<boolean> {
    const previousValue = persistedDraftRef.current;
    persistedDraftRef.current = nextValue;
    try {
      await save();
      return true;
    } catch {
      persistedDraftRef.current = previousValue;
      return false;
    }
  }

  async function persistDraftIfDirty() {
    if (!editingEnabled) {
      return;
    }
    const nextValue = editorRef.current?.readValue() ?? draft;
    const { unsavedText } = translationRow;
    if (
      nextValue === persistedDraftRef.current &&
      (unsavedText === undefined || unsavedText === nextValue)
    ) {
      return;
    }
    await saveOnce(nextValue, () =>
      onUpdateTranslationStepDraft(translationRow.segmentId, nextValue)
    );
  }

  function handleInsertSourceTag(token: DocumentSourceToken, parsed: ParsedInlineMarkup) {
    if (parsed.kind === "fmt" && !translationRow.fmtReinsertionCapable) {
      return;
    }
    const currentValue = editorRef.current?.readValue() ?? draft;
    const result = applySourceTagInsertion({
      allowPairWrap: canWrapWithVisibleFmtPair(parsed, visibleRawTokenCounts),
      currentValue,
      isFocused: focusedRef.current,
      parsed,
      rawToken: token.value,
      selection: focusedRef.current ? selectionRef.current : null,
    });

    if (
      findExceededInsertedRawToken(currentValue, result.insertedRawTokens, visibleRawTokenCounts)
    ) {
      return;
    }

    setDraft(result.value);
    selectionRef.current = result.selection;
    focusedRef.current = true;
    requestAnimationFrame(() => {
      editorRef.current?.focusSelection(result.selection);
    });
  }

  useImperativeHandle(ref, () => ({
    insertSourceTag(token, parsed) {
      handleInsertSourceTag(token, parsed);
    },
  }));

  async function handleConfirm() {
    const nextValue = editorRef.current?.readValue() ?? draft;
    const confirmed = await saveOnce(nextValue, () =>
      onConfirmTranslationStepRow(translationRow.segmentId, nextValue, nextSegmentId)
    );
    if (confirmed && nextSegmentId) {
      onRequestAdvanceFocus(nextSegmentId);
    }
  }

  const placeholder = compact ? "Type translation..." : "Enter translation...";
  const showReadOnlyText = !editingEnabled;

  return (
    <div className="editor-target-frame">
      {showReadOnlyText ? (
        <div
          aria-label={`Read-only target for segment ${ordinal}`}
          className={`editor-target-frame__readonly ${compact ? "editor-target-frame__readonly--compact" : ""}`}
        >
          {draft ? (
            <InlineAwareText allowedRawTokenCounts={visibleRawTokenCounts} value={draft} />
          ) : (
            <span className="editor-grid__placeholder">{placeholder}</span>
          )}
        </div>
      ) : (
        <TargetInlineEditor
          allowedRawTokenCounts={visibleRawTokenCounts}
          ariaLabel={`Target editor for segment ${ordinal}`}
          onChange={setDraft}
          onConfirmShortcut={() => void handleConfirm()}
          onSelectionChange={(nextSelection, isFocused) => {
            selectionRef.current = nextSelection;
            focusedRef.current = isFocused;
            if (!isFocused) {
              void persistDraftIfDirty();
            }
          }}
          ref={editorRef}
          value={draft}
        />
      )}
      <div className="editor-target-frame__actions">
        <span className="editor-target-frame__hint">{confirmShortcutLabel}</span>
        <button
          className="action-btn-minimal"
          disabled={!editingEnabled}
          onClick={() => {
            setDraft(sourceText);
            requestAnimationFrame(() => {
              const end = codePointLength(sourceText);
              editorRef.current?.focusSelection({ end, start: end });
            });
          }}
          type="button"
        >
          <Icon className="icon-sm" name="content_copy" />
        </button>
        <button className="action-btn-minimal" disabled type="button">
          <Icon className="icon-sm" name="library_books" />
        </button>
        <button className="action-btn-minimal" disabled type="button">
          <Icon className="icon-sm" name="skip_next" />
        </button>
        <button
          className="action-btn-minimal action-primary"
          disabled={!editingEnabled}
          onClick={() => void handleConfirm()}
          type="button"
        >
          <Icon className="icon-sm" name="check_circle" />
        </button>
      </div>
    </div>
  );
});

function DocumentRowInteractionBar({
  busy,
  compact = false,
  joinAllowedWithNext,
  joinBlockedReason,
  sourceChanged,
  onJoinNext,
}: {
  busy: boolean;
  compact?: boolean;
  joinAllowedWithNext: boolean;
  joinBlockedReason: string | null;
  sourceChanged: boolean;
  onJoinNext: () => void;
}) {
  const splitHint = `${splitModifierLabel()}-click source tokens to split`;

  return (
    <div className={`document-row-actions ${compact ? "document-row-actions--compact" : ""}`}>
      <span className="document-row-actions__hint">{splitHint}</span>
      {sourceChanged ? (
        <span className="document-row-actions__badge document-row-actions__badge--warning">
          Source changed
        </span>
      ) : null}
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

function InlineAwareText({
  allowedRawTokenCounts,
  muted = false,
  value,
}: {
  allowedRawTokenCounts?: ReadonlyMap<string, number>;
  muted?: boolean;
  value: string;
}) {
  const parts =
    allowedRawTokenCounts == null
      ? tokenizeInlineMarkup(value).map((part) =>
          part.type === "text" ? part : { ...part, tone: "semantic" as const }
        )
      : classifyTargetInlineParts(value, allowedRawTokenCounts);
  if (parts.length === 0) {
    return (
      <span className={`inline-aware-text ${muted ? "inline-aware-text--muted" : ""}`}>
        {value}
      </span>
    );
  }

  return (
    <span className={`inline-aware-text ${muted ? "inline-aware-text--muted" : ""}`}>
      {parts.map((part, index) =>
        part.type === "text" ? (
          <span key={`text:${index}`}>{part.value}</span>
        ) : (
          <InlineMarkupChip
            className="source-inline-chip source-inline-chip-static"
            key={`markup:${index}`}
            parsed={part.parsed}
            rawToken={part.value}
            toneMode={part.tone}
          />
        )
      )}
    </span>
  );
}

function resolveDocumentWorkflowRow(
  row: DocumentSegmentSummary,
  stepRow?: TranslationStepRowSummary,
  unsavedText?: string
): DocumentWorkflowRow {
  return {
    fmtReinsertionCapable: stepRow?.fmtReinsertionCapable ?? false,
    joinAllowedWithNext: row.joinAllowedWithNext ?? false,
    joinBlockedReason: row.joinBlockedReason ?? null,
    ordinal: row.ordinal ?? 0,
    segmentId: row.segmentId ?? "",
    sourceChanged: stepRow?.sourceChanged ?? false,
    sourceText: stepRow?.sourceText ?? row.sourceText ?? "",
    status: stepRow?.status ?? row.status,
    stringId: stepRow?.stringId ?? row.stringId ?? `segment-${row.ordinal ?? 0}`,
    targetText: stepRow?.targetText ?? "",
    unsavedText,
  };
}

function toDocumentSegmentSummary(row: DocumentWorkflowRow): DocumentSegmentSummary {
  return {
    joinAllowedWithNext: row.joinAllowedWithNext,
    joinBlockedReason: row.joinBlockedReason ?? undefined,
    ordinal: row.ordinal,
    segmentId: row.segmentId,
    sourceText: row.sourceText,
    status: row.status,
    stringId: row.stringId,
  };
}

function nextDocumentRowId(
  items: Array<DocumentSegmentSummary | undefined>,
  currentSegmentId: string | null
): string | null {
  if (!currentSegmentId) {
    return null;
  }
  const currentIndex = items.findIndex((row) => row?.segmentId === currentSegmentId);
  if (currentIndex < 0) {
    return null;
  }
  return items.slice(currentIndex + 1).find((row) => row?.segmentId)?.segmentId ?? null;
}

function statusVisual(
  row: Pick<DocumentWorkflowRow, "sourceChanged" | "status">
): StatusVisual {
  if (row.sourceChanged) {
    return {
      icon: "warning",
      label: "Source changed",
      textClass: "status-edited",
      tone: "orange",
    };
  }

  switch ((row.status ?? "").toUpperCase()) {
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
  if (event.target !== event.currentTarget) {
    return;
  }

  if (event.key === "Enter" || event.key === " ") {
    event.preventDefault();
    onSelect();
  }
}
