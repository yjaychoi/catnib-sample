import { describe, expect, it } from "vitest";
import { buildDocumentStringsListRows, buildTmStringsListRows } from "./stringsList";

describe("strings list adapters", () => {
  it("uses exact Okapi string ids and workflow icons for document rows", () => {
    const rows = buildDocumentStringsListRows([
      {
        ordinal: 42,
        segmentId: "segment-42",
        sourceText: "The platform allows you to collaborate.",
        status: "EDITED",
        stringId: "welcome_collaborate_msg",
      },
    ]);

    expect(rows).toEqual([
      {
        id: "segment-42",
        idLabel: "welcome_collaborate_msg",
        kind: "document",
        statusIcon: "edit",
        statusTone: "orange",
        subtitle: null,
        titleParts: [{ type: "text", value: "The platform allows you to collaborate." }],
        title: "The platform allows you to collaborate.",
      },
    ]);
  });

  it("keeps tm rows free of document workflow badges", () => {
    const rows = buildTmStringsListRows([
      {
        id: "tu-1",
        stringId: "tm_med_physician_consult",
        sourceSeg: "Please consult your physician.",
        variants: [{ targetSeg: "医師に相談してください。" }],
      },
    ]);

    expect(rows).toEqual([
      {
        id: "tu-1",
        idLabel: "tm_med_physician_consult",
        kind: "tm",
        statusIcon: null,
        statusTone: "muted",
        subtitle: null,
        titleParts: [{ type: "text", value: "Please consult your physician." }],
        title: "Please consult your physician.",
      },
    ]);
  });

  it("collapses inline markup tokens to compact tag markers in strings list rows", () => {
    const rows = buildDocumentStringsListRows([
      {
        ordinal: 2,
        segmentId: "segment-2",
        sourceText:
          "팀장은 <ph:linebreak;_id=1;_class=explicit-event/>하지만 <fmt:bold>예산은</fmt:bold> 아직 확정되지 않았다.",
        status: "DRAFT",
        stringId: "NFDBB2FA9-tu2",
      },
    ]);

    expect(rows[0]?.title).toBe("팀장은 </>하지만 </>예산은</> 아직 확정되지 않았다.");
    expect(rows[0]?.titleParts).toEqual([
      { type: "text", value: "팀장은 " },
      { type: "tag", value: "</>" },
      { type: "text", value: "하지만 " },
      { type: "tag", value: "</>" },
      { type: "text", value: "예산은" },
      { type: "tag", value: "</>" },
      { type: "text", value: " 아직 확정되지 않았다." },
    ]);
  });
});
