import { describe, expect, it } from "vitest";
import { applySourceTagInsertion } from "./targetInlineEditing";
import { parseInlineMarkupToken } from "./inlineMarkup";

describe("applySourceTagInsertion", () => {
  it("appends a raw token when the target editor is unfocused", () => {
    const parsed = parseInlineMarkupToken("<ph:linebreak;_id=7;_class=explicit-event/>");
    expect(parsed).not.toBeNull();

    expect(
      applySourceTagInsertion({
        currentValue: "Alpha",
        isFocused: false,
        parsed: parsed!,
        rawToken: "<ph:linebreak;_id=7;_class=explicit-event/>",
        selection: null,
      })
    ).toEqual({
      insertedRawTokens: ["<ph:linebreak;_id=7;_class=explicit-event/>"],
      selection: { end: 48, start: 48 },
      value: "Alpha<ph:linebreak;_id=7;_class=explicit-event/>",
    });
  });

  it("wraps a selected range with a visible fmt pair when allowed", () => {
    const parsed = parseInlineMarkupToken("<fmt:bold>");
    expect(parsed).not.toBeNull();

    expect(
      applySourceTagInsertion({
        allowPairWrap: true,
        currentValue: "Alpha Beta",
        isFocused: true,
        parsed: parsed!,
        rawToken: "<fmt:bold>",
        selection: { end: 10, start: 6 },
      })
    ).toEqual({
      insertedRawTokens: ["<fmt:bold>", "</fmt:bold>"],
      selection: { end: 20, start: 16 },
      value: "Alpha <fmt:bold>Beta</fmt:bold>",
    });
  });
});
