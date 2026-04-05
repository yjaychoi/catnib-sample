import type { TranslationMemorySummary, TranslationUnitSummary } from "../model/tmTypes";
import { Icon } from "../../../shared/components/Icon";
import { InlineMarkupChip } from "../../../shared/components/InlineMarkupChip";
import { ScrollContainer } from "../../../shared/components/ScrollContainer";
import { tokenizeInlineMarkup } from "../../../shared/inline/inlineMarkup";

export function TmPane({
  isLoading,
  layoutVariant,
  tm,
  units,
  onSelectRow,
  selectedRowId,
}: {
  isLoading: boolean;
  layoutVariant: "longform" | "traditional";
  tm: TranslationMemorySummary | null;
  units: TranslationUnitSummary[];
  onSelectRow: (row: TranslationUnitSummary) => void;
  selectedRowId: string | null;
}) {
  if (isLoading) {
    return <div className="canvas-message">Loading TM entries...</div>;
  }

  if (tm == null) {
    return <div className="canvas-message">Select a translation memory to open a TM tab.</div>;
  }

  if (units.length === 0) {
    return <div className="canvas-message">No translation units in the current TM.</div>;
  }

  return layoutVariant === "longform" ? (
    <TmLongformPane units={units} onSelectRow={onSelectRow} selectedRowId={selectedRowId} />
  ) : (
    <TmTraditionalPane
      tm={tm}
      units={units}
      onSelectRow={onSelectRow}
      selectedRowId={selectedRowId}
    />
  );
}

function TmLongformPane({
  units,
  onSelectRow,
  selectedRowId,
}: {
  units: TranslationUnitSummary[];
  onSelectRow: (row: TranslationUnitSummary) => void;
  selectedRowId: string | null;
}) {
  return (
    <ScrollContainer axis="y" className="editor-longform">
      <div className="editor-longform__inner">
        {units.map((unit, index) => {
          const active = unit.id === selectedRowId;
          return (
            <div
              className={`editor-longform__row ${active ? "editor-longform__row--active active-segment" : "row-faded"}`}
              key={unit.id ?? `tm-${index}`}
              onClick={() => onSelectRow(unit)}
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
                      liveHint="Live write"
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
                    <InlineAwareText value={unit.variants?.[0]?.targetSeg ?? ""} muted />
                  </div>
                </>
              )}
            </div>
          );
        })}
      </div>
    </ScrollContainer>
  );
}

function TmTraditionalPane({
  tm,
  units,
  onSelectRow,
  selectedRowId,
}: {
  tm: TranslationMemorySummary;
  units: TranslationUnitSummary[];
  onSelectRow: (row: TranslationUnitSummary) => void;
  selectedRowId: string | null;
}) {
  return (
    <ScrollContainer axis="y" className="editor-grid editor-grid--tm">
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

      {units.map((unit, index) => {
        const active = unit.id === selectedRowId;

        return (
          <div
            className={`editor-grid__row ${active ? "editor-grid__row--active active-segment" : "row-faded-grid"}`}
            key={unit.id ?? `tm-${index}`}
            onClick={() => onSelectRow(unit)}
          >
            <div className="editor-grid__index">
              <span
                className={`editor-grid__ordinal ${active ? "editor-grid__ordinal--active" : ""}`}
              >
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
                    liveHint="Live write"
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
      })}
    </ScrollContainer>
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
      <textarea
        aria-label={`Read-only TM target ${ordinal}`}
        className={`editor-target-frame__textarea textarea-autoexpand ${compact ? "editor-target-frame__textarea--compact" : ""}`}
        placeholder={compact ? "Type translation..." : "Enter translation..."}
        readOnly
        value={value}
      />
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
