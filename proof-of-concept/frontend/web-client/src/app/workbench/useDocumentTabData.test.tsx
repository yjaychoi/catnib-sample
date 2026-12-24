import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { renderHook, waitFor } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { useDocumentTabData } from "./useDocumentTabData";

const getDocumentSegmentsMock = vi.fn();
const useGetProjectDocumentEditorMock = vi.fn();

vi.mock("../../api/generated", () => ({
  getDocumentSegments: (...args: unknown[]) => getDocumentSegmentsMock(...args),
  useGetProjectDocumentEditor: (...args: unknown[]) => useGetProjectDocumentEditorMock(...args),
}));

function createWrapper() {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: {
        gcTime: 0,
        retry: false,
      },
    },
  });

  return function Wrapper({ children }: { children: ReactNode }) {
    return <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>;
  };
}

describe("useDocumentTabData", () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it("uses the step source segmentation for step-bound document tabs", async () => {
    useGetProjectDocumentEditorMock.mockReturnValue({
      data: {
        data: {
          activeSegmentation: { segmentationId: "seg-ko" },
          document: { activeSegmentationId: "seg-ko", id: "doc-1", name: "proof.docx" },
          segments: {
            items: [{ segmentId: "segment-ko-1", sourceText: "원본" }],
            limit: 100,
            offset: 0,
            total: 1,
          },
        },
      },
      error: null,
      isLoading: false,
    });
    getDocumentSegmentsMock.mockResolvedValue({
      data: {
        items: [
          {
            joinAllowedWithNext: true,
            joinBlockedReason: null,
            ordinal: 1,
            segmentId: "segment-en-1",
            sourceText: "English pivot source",
            stringId: "slot-1",
            status: "ACTIVE",
          },
        ],
        limit: 100,
        offset: 0,
        total: 1,
      },
    });

    const { result } = renderHook(
      () =>
        useDocumentTabData(
          {
            bottomPanelViews: [],
            documentId: "doc-1",
            id: "tab-1",
            kind: "document",
            projectId: "project-1",
            rightPaneKind: "metadata",
            stepId: "step-de",
            title: "proof.docx",
            workflowLabel: "en-US > de-DE",
          },
          "seg-en"
        ),
      { wrapper: createWrapper() }
    );

    await waitFor(() =>
      expect(result.current.loadedDocumentRows[0]?.sourceText).toBe("English pivot source")
    );

    expect(result.current.activeSegmentationId).toBe("seg-en");
    expect(result.current.loadedDocumentRows[0]?.joinAllowedWithNext).toBe(true);
    expect(result.current.loadedDocumentRows[0]?.joinBlockedReason).toBeNull();
    expect(getDocumentSegmentsMock).toHaveBeenCalledWith(
      "project-1",
      "doc-1",
      "seg-en",
      expect.any(Object),
      expect.any(Object)
    );
  });

  it("falls back to the bootstrap segmentation and initial rows when no step source segmentation is provided", async () => {
    useGetProjectDocumentEditorMock.mockReturnValue({
      data: {
        data: {
          activeSegmentation: { segmentationId: "seg-ko" },
          document: { activeSegmentationId: "seg-ko", id: "doc-1", name: "proof.docx" },
          segments: {
            items: [{ segmentId: "segment-ko-1", sourceText: "원본" }],
            limit: 100,
            offset: 0,
            total: 1,
          },
        },
      },
      error: null,
      isLoading: false,
    });
    const { result } = renderHook(
      () =>
        useDocumentTabData(
          {
            bottomPanelViews: [],
            documentId: "doc-1",
            id: "tab-1",
            kind: "document",
            projectId: "project-1",
            rightPaneKind: "metadata",
            stepId: "step-de",
            title: "proof.docx",
            workflowLabel: "en-US > de-DE",
          },
          null
        ),
      { wrapper: createWrapper() }
    );

    await waitFor(() => expect(result.current.loadedDocumentRows[0]?.sourceText).toBe("원본"));

    expect(result.current.activeSegmentationId).toBe("seg-ko");
    expect(getDocumentSegmentsMock).not.toHaveBeenCalled();
  });
});
