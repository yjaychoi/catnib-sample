import type { HTMLAttributes, ReactNode } from "react";
import { resolveInlineMarkupChipTone, type ParsedInlineMarkup } from "../inline/inlineMarkup";

export function InlineMarkupChip({
  parsed,
  rawToken,
  toneMode = "semantic",
  className,
  ...rest
}: HTMLAttributes<HTMLSpanElement> & {
  parsed: ParsedInlineMarkup;
  rawToken?: string;
  toneMode?: "neutral" | "semantic";
}) {
  const classes = [
    "inline-markup-chip",
    `inline-markup-chip-${parsed.shape}`,
    toneMode === "neutral"
      ? "inline-markup-chip--tone-neutral"
      : `inline-markup-chip--tone-${resolveInlineMarkupChipTone(parsed)}`,
    className,
  ]
    .filter(Boolean)
    .join(" ");

  return (
    <span {...rest} className={classes} data-inline-markup-chip="true" data-raw-token={rawToken}>
      {renderInlineMarkup(parsed)}
    </span>
  );
}

function renderInlineMarkup(parsed: ParsedInlineMarkup): ReactNode {
  const visibleSemantics = parsed.semantics.filter((semantic) => !semantic.metadata);

  if (visibleSemantics.length === 0) {
    return parsed.shape === "closing" ? `/${parsed.fallback}` : parsed.fallback;
  }

  return (
    <>
      {parsed.shape === "closing" ? <span className="inline-markup-slash">/</span> : null}
      {parsed.kind === "ph" ? <span className="inline-markup-kind">ph</span> : null}
      {visibleSemantics.map((semantic, index) => (
        <span className="inline-markup-semantic" key={`${semantic.key}-${index}`}>
          {index > 0 ? <span className="inline-markup-separator">·</span> : null}
          {toCssColor(semantic.value) ? (
            <>
              <span
                className="inline-markup-color-swatch"
                style={{ backgroundColor: toCssColor(semantic.value) ?? undefined }}
                title={semantic.value ?? toCssColor(semantic.value) ?? undefined}
              />
              <span>{semantic.key}</span>
            </>
          ) : (
            <span>{semantic.value ? `${semantic.key}=${semantic.value}` : semantic.key}</span>
          )}
        </span>
      ))}
    </>
  );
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
