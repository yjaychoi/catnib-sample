import { describe, expect, it } from "vitest";
import { tokenizeDocumentSourceText } from "./documentSourceTokens";

describe("tokenizeDocumentSourceText", () => {
  it("keeps inline markup as standalone tokens with canonical token ids", () => {
    expect(
      tokenizeDocumentSourceText("Alpha <ph:linebreak;_id=7;_class=explicit-event/>Beta")
    ).toEqual([
      {
        endOffset: 6,
        startOffset: 0,
        tokenId: "tok:0:6",
        value: "Alpha ",
      },
      {
        endOffset: 49,
        startOffset: 6,
        tokenId: "tok:6:49",
        value: "<ph:linebreak;_id=7;_class=explicit-event/>",
      },
      {
        endOffset: 53,
        startOffset: 49,
        tokenId: "tok:49:53",
        value: "Beta",
      },
    ]);
  });

  it("uses code-point offsets instead of UTF-16 code-unit offsets", () => {
    expect(tokenizeDocumentSourceText("A😀 B")).toEqual([
      {
        endOffset: 3,
        startOffset: 0,
        tokenId: "tok:0:3",
        value: "A😀 ",
      },
      {
        endOffset: 4,
        startOffset: 3,
        tokenId: "tok:3:4",
        value: "B",
      },
    ]);
  });
});
