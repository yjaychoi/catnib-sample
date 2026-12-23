import type { IconName } from "../../../shared/components/Icon";

type StatusTone = "muted" | "orange" | "primary" | "secondary" | "purple";

/** How a document row's workflow status is presented. */
export type StatusVisual = {
  icon: IconName;
  label: string;
  textClass: string;
  tone: StatusTone;
};

const DEFAULT_STATUS_VISUAL: StatusVisual = {
  icon: "circle",
  label: "Not Started",
  textClass: "status-not-started",
  tone: "muted",
};

export function statusVisual(row: {
  sourceChanged?: boolean;
  status?: string | null;
}): StatusVisual {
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
