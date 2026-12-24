import type { DocumentSegmentSummary, TranslationStepRowSummary } from "../../../api/generated";
import type { IconName } from "../../../shared/components/Icon";
import { tokenizeInlineMarkup } from "../../../shared/inline/inlineMarkup";

export interface TranslationUnitListRow {
  id?: string;
  stringId?: string;
  sourceSeg?: string;
  variants?: Array<{
    targetSeg?: string;
  }>;
}

export interface StringsListRow {
  id: string;
  idLabel: string;
  kind: "document" | "tm";
  statusIcon: IconName | null;
  statusTone: "muted" | "primary" | "secondary" | "orange" | "purple";
  subtitle: string | null;
  titleParts: Array<{ type: "text" | "tag"; value: string }>;
  title: string;
}

function normaliseStatusTone(status: string | undefined): StringsListRow["statusTone"] {
  switch ((status ?? "").toUpperCase()) {
    case "CONFIRMED":
      return "secondary";
    case "EDITED":
    case "DRAFT":
      return "orange";
    case "PRETRANSLATED":
      return "primary";
    case "GENERATED":
      return "purple";
    default:
      return "muted";
  }
}

function normaliseStatusIcon(status: string | undefined): IconName {
  switch ((status ?? "").toUpperCase()) {
    case "CONFIRMED":
      return "check_circle";
    case "EDITED":
    case "DRAFT":
      return "edit";
    case "PRETRANSLATED":
      return "bolt";
    case "GENERATED":
      return "auto_awesome";
    default:
      return "circle";
  }
}

export function buildDocumentStringsListRows(
  rows: DocumentSegmentSummary[] | undefined,
  stepRowsBySegmentId?: ReadonlyMap<string, TranslationStepRowSummary>
): StringsListRow[] {
  return (rows ?? []).map((row) => {
    const stepRow =
      row.segmentId && stepRowsBySegmentId ? stepRowsBySegmentId.get(row.segmentId) : undefined;
    const status = stepRow?.status ?? row.status;

    return {
      id: row.segmentId ?? String(row.ordinal ?? "segment"),
      idLabel: row.stringId ?? String(row.ordinal ?? "?"),
      kind: "document",
      statusIcon: normaliseStatusIcon(status),
      statusTone: normaliseStatusTone(status),
      subtitle: stepRow?.sourceChanged ? "Source changed" : null,
      titleParts: summariseInlineMarkupParts(row.sourceText ?? "Untitled segment"),
      title: summariseInlineMarkup(row.sourceText ?? "Untitled segment"),
    };
  });
}

export function buildTmStringsListRows(
  rows: TranslationUnitListRow[] | undefined
): StringsListRow[] {
  return (rows ?? []).map((row, index) => ({
    id: row.id ?? `tm-row-${index}`,
    idLabel: row.stringId ?? `Entry ${index + 1}`,
    kind: "tm",
    statusIcon: null,
    statusTone: "muted",
    subtitle: null,
    titleParts: summariseInlineMarkupParts(row.sourceSeg ?? "Untitled entry"),
    title: summariseInlineMarkup(row.sourceSeg ?? "Untitled entry"),
  }));
}

function summariseInlineMarkup(value: string): string {
  return summariseInlineMarkupParts(value)
    .map((part) => part.value)
    .join("");
}

function summariseInlineMarkupParts(value: string): Array<{ type: "text" | "tag"; value: string }> {
  const parts = tokenizeInlineMarkup(value);
  if (parts.length === 0) {
    return [{ type: "text", value }];
  }

  return parts.map((part) =>
    part.type === "text" ? { type: "text", value: part.value } : { type: "tag", value: "</>" }
  );
}
