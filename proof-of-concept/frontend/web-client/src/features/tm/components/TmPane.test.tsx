import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { TmPane } from "./TmPane";

const tm = {
  id: "tm-1",
  name: "Legal TM",
  sourceLang: "en-US",
  targetLangs: ["fr-FR"],
};

const unitsWindow = {
  hasItems: true,
  hasNextPage: false,
  isFetchingNextPage: false,
  isLoading: false,
  items: [
    {
      id: "tu-1",
      sourceSeg: "Source segment",
      variants: [{ targetSeg: "Segment cible" }],
    },
  ],
  loadedItems: [
    {
      id: "tu-1",
      sourceSeg: "Source segment",
      variants: [{ targetSeg: "Segment cible" }],
    },
  ],
  loadMoreForIndex: () => undefined,
  total: 1,
};

describe("TmPane", () => {
  it("downgrades active TM targets to explicit read-only chrome in both layouts", () => {
    const { rerender } = render(
      <TmPane
        isLoading={false}
        layoutVariant="longform"
        onSelectRow={() => undefined}
        selectedRowId="tu-1"
        tm={tm}
        unitsWindow={unitsWindow}
      />
    );

    expect(screen.getByLabelText(/read-only tm target 1/i)).not.toBeNull();
    expect(screen.getByText("Read-only")).not.toBeNull();
    expect(screen.queryByRole("textbox")).toBeNull();

    rerender(
      <TmPane
        isLoading={false}
        layoutVariant="traditional"
        onSelectRow={() => undefined}
        selectedRowId="tu-1"
        tm={tm}
        unitsWindow={unitsWindow}
      />
    );

    expect(screen.getByLabelText(/read-only tm target 1/i)).not.toBeNull();
    expect(screen.getByText("Read-only")).not.toBeNull();
    expect(screen.queryByRole("textbox")).toBeNull();
  });
});
