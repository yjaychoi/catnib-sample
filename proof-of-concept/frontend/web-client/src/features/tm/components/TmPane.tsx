import type { TranslationMemorySummary, TranslationUnitSummary } from "../model/tmTypes";
import { Icon } from "../../../shared/components/Icon";
import { InlineMarkupChip } from "../../../shared/components/InlineMarkupChip";
import { VirtualizedList } from "../../../shared/components/VirtualizedList";
import type { PageWindowResult } from "../../../shared/pagination/usePagedWindow";
import { tokenizeInlineMarkup } from "../../../shared/inline/inlineMarkup";

export function TmPane({
  isLoading,
  layoutVariant,
  tm,
  unitsWindow,
  onSelectRow,
  selectedRowId,
}: {
  isLoading: boolean;
  layoutVariant: "longform" | "traditional";
  tm: TranslationMemorySummary | null;
  unitsWindow: PageWindowResult<TranslationUnitSummary>;
  onSelectRow: (row: TranslationUnitSummary) => void;
  selectedRowId: string | null;
}) {
  if (isLoading) {
    return <div className="canvas-message">Loading TM entries...</div>;
  }

  if (tm == null) {
    return <div className="canvas-message">Select a translation memory to open a TM tab.</div>;
  }

  if (unitsWindow.total === 0) {
    return <div className="canvas-message">No translation units in the current TM.</div>;
  }

  return layoutVariant === "longform" ? (
    <TmLongformPane
      onSelectRow={onSelectRow}
      selectedRowId={selectedRowId}
      unitsWindow={unitsWindow}
    />
  ) : (
    <TmTraditionalPane
      onSelectRow={onSelectRow}
      selectedRowId={selectedRowId}
      tm={tm}
      unitsWindow={unitsWindow}
    />
  );
}

function TmLongformPane({
  onSelectRow,
  selectedRowId,
  unitsWindow,
}: {
  onSelectRow: (row: TranslationUnitSummary) => void;
  selectedRowId: string | null;
  unitsWindow: PageWindowResult<TranslationUnitSummary>;
}) {
  return (
    <VirtualizedList
      className="editor-longform"
      count={unitsWindow.total}
      estimateSize={110}
      getItemKey={(unit, index) => unit?.id ?? `tm-row-${index}`}
      items={unitsWindow.items}
      onRangeChange={unitsWindow.loadMoreForIndex}
      renderItem={({ item, index }) =>
        item ? (
          <div className="editor-longform__item">
            <TmLongformRow
              active={item.id === selectedRowId}
              index={index}
              onSelectRow={onSelectRow}
              unit={item}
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

function TmTraditionalPane({
  onSelectRow,
  selectedRowId,
  tm,
  unitsWindow,
}: {
  onSelectRow: (row: TranslationUnitSummary) => void;
  selectedRowId: string | null;
  tm: TranslationMemorySummary;
  unitsWindow: PageWindowResult<TranslationUnitSummary>;
}) {
  return (
    <div className="editor-grid editor-grid--tm">
      <div className="editor-grid__header editor-grid__header--tm">
        <div className="editor-grid__index-heading">#</div>
        <div className="editor-grid__columns editor-grid__columns--two">
          <div className="editor-grid__heading editor-grid__heading--with-icon">
            <Icon className="icon-xs text-fg-dim" name="flag" />
            <span>Source ({tm.sourceLang ?? "--"})</span>
          </div>
          <div className="editor-grid__heading editor-grid__heading--with-icon">
            <Icon className="icon-xs text-fg-dim" name="flag" />
            <span>Target ({tm.targetLangs?.[0] ?? "--"})</span>
          </div>
        </div>
      </div>
      <VirtualizedList
        className="editor-grid__viewport"
        count={unitsWindow.total}
        estimateSize={86}
        getItemKey={(unit, index) => unit?.id ?? `tm-grid-row-${index}`}
        items={unitsWindow.items}
        onRangeChange={unitsWindow.loadMoreForIndex}
        renderItem={({ item, index }) =>
          item ? (
            <TmTraditionalRow
              active={item.id === selectedRowId}
              index={index}
              onSelectRow={onSelectRow}
              unit={item}
            />
          ) : (
            <div className="editor-grid__row editor-grid__row--placeholder" data-index={index} />
          )
        }
      />
    </div>
  );
}

function TmLongformRow({
  active,
  index,
  onSelectRow,
  unit,
}: {
  active: boolean;
  index: number;
  onSelectRow: (row: TranslationUnitSummary) => void;
  unit: TranslationUnitSummary;
}) {
  return (
    <div
      aria-pressed={active}
      className={`editor-longform__row ${active ? "editor-longform__row--active active-segment" : "row-faded"}`}
      onClick={() => onSelectRow(unit)}
      onKeyDown={(event) => handleRowKeyDown(event, () => onSelectRow(unit))}
      role="button"
      tabIndex={0}
    >
      {active ? (
        <>
          <div className="segment-state-header">
            <span className="segment-id">{displayOrdinal(unit, index)}</span>
            <span className="text-fg-dim">-</span>
            <span className="segment-string-id">{displayEntryId(unit, index)}</span>
          </div>
          <div className="editor-longform__source">
            <InlineAwareText value={unit.sourceSeg ?? ""} />
          </div>
          <div className="editor-longform__target">
            <TmTargetFrame
              liveHint="Read-only"
              ordinal={displayOrdinal(unit, index)}
              value={unit.variants?.[0]?.targetSeg ?? ""}
            />
          </div>
        </>
      ) : (
        <>
          <div className="editor-longform__index">{displayOrdinal(unit, index)}</div>
          <div className="editor-longform__source">
            <InlineAwareText value={unit.sourceSeg ?? ""} />
          </div>
          <div className="editor-longform__plain-target">
            <InlineAwareText muted value={unit.variants?.[0]?.targetSeg ?? ""} />
          </div>
        </>
      )}
    </div>
  );
}

function TmTraditionalRow({
  active,
  index,
  onSelectRow,
  unit,
}: {
  active: boolean;
  index: number;
  onSelectRow: (row: TranslationUnitSummary) => void;
  unit: TranslationUnitSummary;
}) {
  return (
    <div
      aria-pressed={active}
      className={`editor-grid__row ${active ? "editor-grid__row--active active-segment" : "row-faded-grid"}`}
      onClick={() => onSelectRow(unit)}
      onKeyDown={(event) => handleRowKeyDown(event, () => onSelectRow(unit))}
      role="button"
      tabIndex={0}
    >
      <div className="editor-grid__index">
        <span className={`editor-grid__ordinal ${active ? "editor-grid__ordinal--active" : ""}`}>
          {displayOrdinal(unit, index)}
        </span>
      </div>
      <div className="editor-grid__body editor-grid__body--two">
        <div className="editor-grid__cell editor-grid__cell--source">
          <InlineAwareText value={unit.sourceSeg ?? ""} />
          {active ? (
            <span className="segment-string-id editor-grid__inline-id">
              {displayEntryId(unit, index)}
            </span>
          ) : null}
        </div>
        <div className="editor-grid__cell editor-grid__cell--target">
          {active ? (
            <TmTargetFrame
              compact
              liveHint="Read-only"
              ordinal={displayOrdinal(unit, index)}
              value={unit.variants?.[0]?.targetSeg ?? ""}
            />
          ) : (
            <InlineAwareText value={unit.variants?.[0]?.targetSeg ?? ""} />
          )}
        </div>
      </div>
    </div>
  );
}

function TmTargetFrame({
  compact = false,
  liveHint,
  ordinal,
  value,
}: {
  compact?: boolean;
  liveHint: string;
  ordinal: string;
  value: string;
}) {
  return (
    <div className="editor-target-frame">
      <div
        aria-label={`Read-only TM target ${ordinal}`}
        className={`editor-target-frame__readonly ${compact ? "editor-target-frame__readonly--compact" : ""}`}
      >
        {value ? (
          <InlineAwareText value={value} />
        ) : (
          <span className="editor-grid__placeholder">
            {compact ? "Read-only target..." : "Read-only target"}
          </span>
        )}
      </div>
      <div className="editor-target-frame__actions editor-target-frame__actions--hint-only">
        <span className="editor-target-frame__hint">{liveHint}</span>
      </div>
    </div>
  );
}

function InlineAwareText({ muted = false, value }: { muted?: boolean; value: string }) {
  const parts = tokenizeInlineMarkup(value);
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
          />
        )
      )}
    </span>
  );
}

function displayEntryId(unit: TranslationUnitSummary, index: number): string {
  return unit.stringId ?? `Entry ${index + 1}`;
}

function displayOrdinal(unit: TranslationUnitSummary, index: number): string {
  const numeric = unit.stringId?.match(/(\d+)(?!.*\d)/)?.[1];
  return numeric ?? String(index + 1);
}

function handleRowKeyDown(event: React.KeyboardEvent<HTMLElement>, onSelect: () => void) {
  if (event.key === "Enter" || event.key === " ") {
    event.preventDefault();
    onSelect();
  }
}
