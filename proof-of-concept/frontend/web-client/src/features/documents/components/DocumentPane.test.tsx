import { createEvent, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { type ReactNode, useState } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { DocumentPane } from "./DocumentPane";

vi.mock("../../../shared/components/VirtualizedList", () => ({
  VirtualizedList: ({
    className,
    items,
    renderItem,
  }: {
    className?: string;
    items: Array<unknown>;
    renderItem: (args: { item: unknown; index: number }) => ReactNode;
  }) => (
    <div className={className}>
      {items.map((item, index) => (
        <div key={index}>{renderItem({ item, index })}</div>
      ))}
    </div>
  ),
}));

function setPlatform(value: string) {
  Object.defineProperty(window.navigator, "platform", {
    configurable: true,
    value,
  });
}

const rowsWindow = {
  hasItems: true,
  hasNextPage: false,
  isFetchingNextPage: false,
  isLoading: false,
  items: [
    {
      ordinal: 1,
      joinAllowedWithNext: false,
      joinBlockedReason: "Hard boundary",
      segmentId: "segment-1",
      sourceText: "Welcome back to catnib.",
      stringId: "welcome_back_msg",
      status: "CONFIRMED",
    },
    {
      ordinal: 2,
      joinAllowedWithNext: true,
      joinBlockedReason: undefined,
      segmentId: "segment-2",
      sourceText: "The platform allows you to collaborate.",
      stringId: "welcome_collaborate_msg",
      status: "EDITED",
    },
  ],
  loadedItems: [
    {
      ordinal: 1,
      joinAllowedWithNext: false,
      joinBlockedReason: "Hard boundary",
      segmentId: "segment-1",
      sourceText: "Welcome back to catnib.",
      stringId: "welcome_back_msg",
      status: "CONFIRMED",
    },
    {
      ordinal: 2,
      joinAllowedWithNext: true,
      joinBlockedReason: undefined,
      segmentId: "segment-2",
      sourceText: "The platform allows you to collaborate.",
      stringId: "welcome_collaborate_msg",
      status: "EDITED",
    },
  ],
  loadMoreForIndex: vi.fn(),
  total: 2,
};

const defaultStepRowsBySegmentId = new Map();

const defaultDocumentPaneProps = {
  documentInteractionBusy: false,
  error: null,
  isLoading: false,
  onConfirmTranslationStepRow: vi.fn(),
  onJoinNextRow: vi.fn(),
  onSelectRow: vi.fn(),
  onSplitRowToken: vi.fn(),
  onUpdateTranslationStepDraft: vi.fn(),
  rowsWindow,
  selectedRowId: "segment-1",
  stepDetail: null,
  stepEditingEnabled: false,
  stepError: null,
  stepLoading: false,
  stepRowsBySegmentId: defaultStepRowsBySegmentId,
  stepWorkflowBusy: false,
};

describe("DocumentPane", () => {
  afterEach(() => {
    vi.restoreAllMocks();
    setPlatform("MacIntel");
  });

  it("wraps longform rows in the constrained longform item shell", () => {
    const onSelectRow = vi.fn();
    const { container } = render(
      <DocumentPane
        {...defaultDocumentPaneProps}
        bootstrap={{
          activeSegmentation: {
            branchId: "branch-1",
            language: "ko-KR",
            ruleProfileId: "default",
            segmentCount: 2,
            segmentationId: "seg-1",
          },
          document: {
            id: "document-1",
            name: "manual.xliff",
            sourceLang: "ko-KR",
          },
        }}
        layoutVariant="longform"
        onSelectRow={onSelectRow}
      />
    );

    expect(
      container.querySelector(".editor-longform__item .editor-longform__row--active")
    ).not.toBeNull();
  }, 10000);

  it("supports keyboard selection on document rows in the traditional layout", async () => {
    const onSelectRow = vi.fn();

    render(
      <DocumentPane
        {...defaultDocumentPaneProps}
        bootstrap={{
          activeSegmentation: {
            branchId: "branch-1",
            language: "ko-KR",
            ruleProfileId: "default",
            segmentCount: 2,
            segmentationId: "seg-1",
          },
          document: {
            id: "document-1",
            name: "manual.xliff",
            sourceLang: "ko-KR",
          },
        }}
        layoutVariant="traditional"
        onSelectRow={onSelectRow}
      />
    );

    const row = screen.getByRole("button", { name: /the platform allows you to collaborate/i });
    fireEvent.click(row);
    expect(onSelectRow).toHaveBeenCalledWith(rowsWindow.items[1]);
  });

  it("shows join affordances and split hints on the active document row", () => {
    setPlatform("MacIntel");
    render(
      <DocumentPane
        {...defaultDocumentPaneProps}
        bootstrap={{
          activeSegmentation: {
            branchId: "branch-1",
            language: "ko-KR",
            ruleProfileId: "default",
            segmentCount: 2,
            segmentationId: "seg-1",
          },
          document: {
            id: "document-1",
            name: "manual.xliff",
            sourceLang: "ko-KR",
          },
        }}
        layoutVariant="longform"
        selectedRowId="segment-2"
      />
    );

    expect(screen.getByText(/^Join next$/)).not.toBeNull();
    expect(screen.getByText(/click source tokens to split/i)).not.toBeNull();
  });

  it("routes source-token modifier clicks to the split callback", () => {
    setPlatform("MacIntel");
    const onSplitRowToken = vi.fn();

    render(
      <DocumentPane
        {...defaultDocumentPaneProps}
        bootstrap={{
          activeSegmentation: {
            branchId: "branch-1",
            language: "ko-KR",
            ruleProfileId: "default",
            segmentCount: 2,
            segmentationId: "seg-1",
          },
          document: {
            id: "document-1",
            name: "manual.xliff",
            sourceLang: "ko-KR",
          },
        }}
        layoutVariant="traditional"
        selectedRowId="segment-2"
        onSplitRowToken={onSplitRowToken}
      />
    );

    fireEvent.click(screen.getAllByTitle(/click to split after this token\./i)[0], {
      metaKey: true,
    });
    expect(onSplitRowToken).toHaveBeenCalledWith(
      rowsWindow.items[1],
      expect.objectContaining({ tokenId: "tok:0:3" })
    );
  });

  it("keeps segmentation actions available even when target editing is disabled", () => {
    setPlatform("MacIntel");
    const onSplitRowToken = vi.fn();

    render(
      <DocumentPane
        {...defaultDocumentPaneProps}
        bootstrap={{
          activeSegmentation: {
            branchId: "branch-step",
            language: "en-US",
            ruleProfileId: "default",
            segmentCount: 2,
            segmentationId: "seg-step",
          },
          document: {
            id: "document-1",
            name: "manual.xliff",
            sourceBranchId: "branch-source",
            sourceLang: "ko-KR",
          },
        }}
        layoutVariant="traditional"
        onSplitRowToken={onSplitRowToken}
        selectedRowId="segment-2"
        stepEditingEnabled={false}
      />
    );

    expect(screen.getByText(/^Join next$/)).not.toBeNull();

    fireEvent.click(screen.getAllByTitle(/click to split after this token\./i)[0], {
      metaKey: true,
    });
    expect(onSplitRowToken).toHaveBeenCalledWith(
      rowsWindow.items[1],
      expect.objectContaining({ tokenId: "tok:0:3" })
    );
  });

  it("renders protected chips instead of raw inline markup in the active target editor", () => {
    render(
      <DocumentPane
        {...defaultDocumentPaneProps}
        bootstrap={{
          activeSegmentation: {
            branchId: "branch-1",
            language: "ko-KR",
            ruleProfileId: "default",
            segmentCount: 2,
            segmentationId: "seg-1",
          },
          document: {
            id: "document-1",
            name: "manual.xliff",
            sourceLang: "ko-KR",
          },
        }}
        layoutVariant="longform"
        selectedRowId="segment-2"
        stepDetail={{
          readiness: {
            exportReady: false,
            handoffReady: false,
            reason: "Every row must be confirmed before handoff.",
          },
          rows: [
            {
              fmtReinsertionCapable: true,
              ordinal: 2,
              sourceSegmentId: "segment-2",
              sourceText:
                "The platform<ph:linebreak;_id=7;_class=explicit-event/>allows you to collaborate.",
              status: "DRAFT",
              stringId: "welcome_collaborate_msg",
              targetText: "Bonjour<ph:linebreak;_id=7;_class=explicit-event/>Monde",
              translationId: "translation-2",
            },
          ],
          step: {
            sourceBranchId: "branch-1",
            sourceLang: "ko-KR",
            sourceSegmentationId: "seg-1",
            status: "ACTIVE",
            stepId: "step-1",
            targetBranchId: "branch-2",
            targetLang: "fr-FR",
          },
        }}
        stepEditingEnabled
        stepRowsBySegmentId={
          new Map([
            [
              "segment-2",
              {
                fmtReinsertionCapable: true,
                ordinal: 2,
                sourceSegmentId: "segment-2",
                sourceText:
                  "The platform<ph:linebreak;_id=7;_class=explicit-event/>allows you to collaborate.",
                status: "DRAFT",
                stringId: "welcome_collaborate_msg",
                targetText: "Bonjour<ph:linebreak;_id=7;_class=explicit-event/>Monde",
                translationId: "translation-2",
              },
            ],
          ])
        }
      />
    );

    expect(
      screen.getByRole("textbox", { name: /target editor for segment 2/i }).textContent
    ).not.toContain("<ph:linebreak");
    expect(screen.getAllByText("linebreak").length).toBeGreaterThan(0);
  });

  it("renders recognized source-absent target tags as neutral chips in inactive rows", () => {
    const { container } = render(
      <DocumentPane
        {...defaultDocumentPaneProps}
        bootstrap={{
          activeSegmentation: {
            branchId: "branch-1",
            language: "ko-KR",
            ruleProfileId: "default",
            segmentCount: 2,
            segmentationId: "seg-1",
          },
          document: {
            id: "document-1",
            name: "manual.xliff",
            sourceLang: "ko-KR",
          },
        }}
        layoutVariant="traditional"
        selectedRowId="segment-1"
        stepDetail={{
          readiness: {
            exportReady: false,
            handoffReady: false,
            reason: "Every row must be confirmed before handoff.",
          },
          rows: [
            {
              fmtReinsertionCapable: true,
              ordinal: 2,
              sourceSegmentId: "segment-2",
              sourceText: "The platform allows you to collaborate.",
              status: "DRAFT",
              stringId: "welcome_collaborate_msg",
              targetText: "Bonjour<code:tab>Monde",
              translationId: "translation-2",
            },
          ],
          step: {
            sourceBranchId: "branch-1",
            sourceLang: "ko-KR",
            sourceSegmentationId: "seg-1",
            status: "ACTIVE",
            stepId: "step-1",
            targetBranchId: "branch-2",
            targetLang: "fr-FR",
          },
        }}
        stepEditingEnabled
        stepRowsBySegmentId={
          new Map([
            [
              "segment-2",
              {
                fmtReinsertionCapable: true,
                ordinal: 2,
                sourceSegmentId: "segment-2",
                sourceText: "The platform allows you to collaborate.",
                status: "DRAFT",
                stringId: "welcome_collaborate_msg",
                targetText: "Bonjour<code:tab>Monde",
                translationId: "translation-2",
              },
            ],
          ])
        }
      />
    );

    const neutralChip = container.querySelector(
      '.inline-markup-chip--tone-neutral[data-raw-token="<code:tab>"]'
    );
    expect(neutralChip).not.toBeNull();
    expect(screen.getByText("tab")).not.toBeNull();
    expect(container.textContent).not.toContain("<code:tab>");
  });

  it("confirms on the platform primary modifier plus Enter and moves focus to the next segment editor", async () => {
    function Harness() {
      const [selectedRowId, setSelectedRowId] = useState("segment-1");
      const onConfirmTranslationStepRow = vi.fn(
        async (_segmentId: string, _targetText: string, nextSegmentId?: string | null) => {
          if (nextSegmentId) {
            setSelectedRowId(nextSegmentId);
          }
        }
      );

      return (
        <DocumentPane
          {...defaultDocumentPaneProps}
          bootstrap={{
            activeSegmentation: {
              branchId: "branch-1",
              language: "ko-KR",
              ruleProfileId: "default",
              segmentCount: 2,
              segmentationId: "seg-1",
            },
            document: {
              id: "document-1",
              name: "manual.xliff",
              sourceLang: "ko-KR",
            },
          }}
          layoutVariant="traditional"
          onConfirmTranslationStepRow={onConfirmTranslationStepRow}
          selectedRowId={selectedRowId}
          stepDetail={{
            readiness: {
              exportReady: false,
              handoffReady: false,
              reason: "Every row must be confirmed before handoff.",
            },
            rows: [
              {
                fmtReinsertionCapable: true,
                ordinal: 1,
                sourceSegmentId: "segment-1",
                sourceText: "Welcome back to catnib.",
                status: "DRAFT",
                stringId: "welcome_back_msg",
                targetText: "Bonjour",
                translationId: "translation-1",
              },
              {
                fmtReinsertionCapable: true,
                ordinal: 2,
                sourceSegmentId: "segment-2",
                sourceText: "The platform allows you to collaborate.",
                status: "NOT_STARTED",
                stringId: "welcome_collaborate_msg",
                targetText: "",
                translationId: "translation-2",
              },
            ],
            step: {
              sourceBranchId: "branch-1",
              sourceLang: "ko-KR",
              sourceSegmentationId: "seg-1",
              status: "ACTIVE",
              stepId: "step-1",
              targetBranchId: "branch-2",
              targetLang: "fr-FR",
            },
          }}
          stepEditingEnabled
          stepRowsBySegmentId={
            new Map([
              [
                "segment-1",
                {
                  fmtReinsertionCapable: true,
                  ordinal: 1,
                  sourceSegmentId: "segment-1",
                  sourceText: "Welcome back to catnib.",
                  status: "DRAFT",
                  stringId: "welcome_back_msg",
                  targetText: "Bonjour",
                  translationId: "translation-1",
                },
              ],
              [
                "segment-2",
                {
                  fmtReinsertionCapable: true,
                  ordinal: 2,
                  sourceSegmentId: "segment-2",
                  sourceText: "The platform allows you to collaborate.",
                  status: "NOT_STARTED",
                  stringId: "welcome_collaborate_msg",
                  targetText: "",
                  translationId: "translation-2",
                },
              ],
            ])
          }
        />
      );
    }

    render(<Harness />);

    const firstEditor = screen.getByRole("textbox", { name: /target editor for segment 1/i });
    fireEvent.focus(firstEditor);
    fireEvent.keyDown(firstEditor, { code: "Enter", key: "Enter", metaKey: true });

    await waitFor(() =>
      expect(document.activeElement).toBe(
        screen.getByRole("textbox", { name: /target editor for segment 2/i })
      )
    );
  });

  describe("while saves are in flight", () => {
    const bootstrap = {
      activeSegmentation: { segmentCount: 2, segmentationId: "seg-1" },
      document: { id: "document-1", name: "manual.docx", sourceLang: "en-US" },
    };
    const stepRows = (targetText: string) =>
      new Map([
        [
          "segment-1",
          {
            ordinal: 1,
            sourceSegmentId: "segment-1",
            sourceText: "Welcome back to catnib.",
            status: "DRAFT",
            stringId: "welcome_back_msg",
            targetText,
            translationId: "translation-1",
          },
        ],
      ]);
    const editor = () => screen.getByRole("textbox", { name: /target editor for segment 1/i });
    const typeText = (text: string) => {
      editor().textContent = text;
      fireEvent.input(editor());
    };

    it("keeps the editor and what is typed when an earlier draft save comes back", () => {
      const pane = (targetText: string) => (
        <DocumentPane
          {...defaultDocumentPaneProps}
          bootstrap={bootstrap}
          layoutVariant="longform"
          stepEditingEnabled
          stepRowsBySegmentId={stepRows(targetText)}
        />
      );
      const { rerender } = render(pane("Bon"));
      const original = editor();
      fireEvent.focus(original);
      typeText("Bonjour");

      rerender(pane("Bonj"));

      expect(editor()).toBe(original);
      expect(editor().textContent).toBe("Bonjour");
    });

    it("takes over text that changed elsewhere when nothing was typed", () => {
      const pane = (targetText: string) => (
        <DocumentPane
          {...defaultDocumentPaneProps}
          bootstrap={bootstrap}
          layoutVariant="longform"
          stepEditingEnabled
          stepRowsBySegmentId={stepRows(targetText)}
        />
      );
      const { rerender } = render(pane("Bon"));

      rerender(pane("Salut"));

      expect(editor().textContent).toBe("Salut");
    });

    it("keeps text that could not be saved when another row is selected", async () => {
      const onUpdateTranslationStepDraft = vi.fn(async () => {
        throw new Error("offline");
      });
      const pane = (selectedRowId: string) => (
        <DocumentPane
          {...defaultDocumentPaneProps}
          bootstrap={bootstrap}
          layoutVariant="longform"
          onUpdateTranslationStepDraft={onUpdateTranslationStepDraft}
          selectedRowId={selectedRowId}
          stepEditingEnabled
          stepRowsBySegmentId={stepRows("Bon")}
        />
      );
      const { rerender } = render(pane("segment-1"));
      fireEvent.focus(editor());
      typeText("Bonjour");
      fireEvent.blur(editor());
      await waitFor(() => expect(onUpdateTranslationStepDraft).toHaveBeenCalledOnce());

      rerender(pane("segment-2"));
      expect(screen.queryByText("Bonjour")).not.toBeNull();
      rerender(pane("segment-1"));
      expect(editor().textContent).toBe("Bonjour");

      onUpdateTranslationStepDraft.mockResolvedValueOnce(undefined as never);
      fireEvent.focus(editor());
      fireEvent.blur(editor());
      await waitFor(() => expect(onUpdateTranslationStepDraft).toHaveBeenCalledTimes(2));
      rerender(pane("segment-2"));
      expect(await screen.findByText("Bon")).not.toBeNull();
    });

    it("does not send a draft when focus leaves during a confirmation", async () => {
      let finishConfirm = () => {};
      const onConfirmTranslationStepRow = vi.fn(
        () => new Promise<void>((resolve) => (finishConfirm = resolve))
      );
      const onUpdateTranslationStepDraft = vi.fn(async () => {});
      render(
        <DocumentPane
          {...defaultDocumentPaneProps}
          bootstrap={bootstrap}
          layoutVariant="longform"
          onConfirmTranslationStepRow={onConfirmTranslationStepRow}
          onUpdateTranslationStepDraft={onUpdateTranslationStepDraft}
          stepEditingEnabled
          stepRowsBySegmentId={stepRows("Bon")}
        />
      );
      fireEvent.focus(editor());
      typeText("Bonjour");

      fireEvent.keyDown(editor(), { code: "Enter", key: "Enter", metaKey: true });
      fireEvent.blur(editor());
      finishConfirm();

      await waitFor(() => expect(onConfirmTranslationStepRow).toHaveBeenCalledOnce());
      expect(onUpdateTranslationStepDraft).not.toHaveBeenCalled();
    });
  });

  it("does not let the row-level space shortcut cancel spaces typed in the target editor", () => {
    const onSelectRow = vi.fn();

    render(
      <DocumentPane
        {...defaultDocumentPaneProps}
        bootstrap={{
          activeSegmentation: {
            branchId: "branch-1",
            language: "ko-KR",
            ruleProfileId: "default",
            segmentCount: 2,
            segmentationId: "seg-1",
          },
          document: {
            id: "document-1",
            name: "manual.xliff",
            sourceLang: "ko-KR",
          },
        }}
        layoutVariant="traditional"
        onSelectRow={onSelectRow}
        selectedRowId="segment-2"
        stepDetail={{
          readiness: {
            exportReady: false,
            handoffReady: false,
            reason: "Every row must be confirmed before handoff.",
          },
          rows: [
            {
              fmtReinsertionCapable: true,
              ordinal: 2,
              sourceSegmentId: "segment-2",
              sourceText: "The platform allows you to collaborate.",
              status: "DRAFT",
              stringId: "welcome_collaborate_msg",
              targetText: "Bonjour",
              translationId: "translation-2",
            },
          ],
          step: {
            sourceBranchId: "branch-1",
            sourceLang: "ko-KR",
            sourceSegmentationId: "seg-1",
            status: "ACTIVE",
            stepId: "step-1",
            targetBranchId: "branch-2",
            targetLang: "fr-FR",
          },
        }}
        stepEditingEnabled
        stepRowsBySegmentId={
          new Map([
            [
              "segment-2",
              {
                fmtReinsertionCapable: true,
                ordinal: 2,
                sourceSegmentId: "segment-2",
                sourceText: "The platform allows you to collaborate.",
                status: "DRAFT",
                stringId: "welcome_collaborate_msg",
                targetText: "Bonjour",
                translationId: "translation-2",
              },
            ],
          ])
        }
      />
    );

    const editor = screen.getByRole("textbox", { name: /target editor for segment 2/i });
    const event = createEvent.keyDown(editor, { key: " " });

    fireEvent(editor, event);

    expect(event.defaultPrevented).toBe(false);
    expect(onSelectRow).not.toHaveBeenCalled();
  });
});
