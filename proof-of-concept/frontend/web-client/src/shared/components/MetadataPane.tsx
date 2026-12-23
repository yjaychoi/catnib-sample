import { useMemo, useState, type ReactNode } from "react";
import { useQueryClient } from "@tanstack/react-query";
import {
  getGetDocumentSegmentAnnotationQueryKey,
  useGetDocumentSegmentAnnotation,
  useUpdateDocumentSegmentAnnotation,
  type DocumentEditorBootstrap,
  type DocumentReferenceDataSummary,
  type DocumentSegmentAnnotationSummary,
  type DocumentSegmentSummary,
  type UpdateDocumentSegmentAnnotationCommand,
} from "../../api/generated";
import type {
  TranslationMemorySummary,
  TranslationUnitSummary,
} from "../../features/tm/model/tmTypes";
import { ScrollContainer } from "./ScrollContainer";

type DocumentContext = {
  documentId: string;
  projectId: string;
};

type AnnotationDraft = {
  labelsText: string;
  listener: string;
  period: string;
  politeness: string;
  scene: string;
  speaker: string;
};

function MetadataSection({ children, label }: { children: ReactNode; label: string }) {
  return (
    <section className="metadata-section">
      <h3>{label}</h3>
      <div className="metadata-list">{children}</div>
    </section>
  );
}

function MetadataRow({ label, value }: { label: string; value: string }) {
  return (
    <div className="metadata-row">
      <span>{label}</span>
      <span>{value}</span>
    </div>
  );
}

export function MetadataPane({
  documentBootstrap,
  documentContext,
  segmentCount,
  selectedDocumentSegment,
  selectedRowStatus,
  selectedTmUnit,
  tm,
}: {
  documentBootstrap: DocumentEditorBootstrap | null;
  documentContext: DocumentContext | null;
  segmentCount: number;
  selectedRowStatus: string | null;
  selectedDocumentSegment: DocumentSegmentSummary | null;
  selectedTmUnit: TranslationUnitSummary | null;
  tm: TranslationMemorySummary | null;
}) {
  return (
    <ScrollContainer axis="y" className="metadata-pane">
      <div className="metadata-pane__content">
        {documentBootstrap ? (
          <>
            <MetadataSection label="Document">
              <MetadataRow label="Name" value={documentBootstrap.document?.name ?? "--"} />
              <MetadataRow label="Format" value={documentBootstrap.document?.formatKind ?? "--"} />
              <MetadataRow
                label="Source Lang"
                value={documentBootstrap.document?.sourceLang ?? "--"}
              />
              <MetadataRow label="Segments" value={String(segmentCount)} />
            </MetadataSection>

            {documentContext &&
            selectedDocumentSegment?.segmentId &&
            selectedDocumentSegment.segmentationId ? (
              <DocumentMetadataEditor
                documentContext={documentContext}
                key={`${selectedDocumentSegment.segmentationId}:${selectedDocumentSegment.segmentId}`}
                referenceData={documentBootstrap.referenceData}
                selectedDocumentSegment={selectedDocumentSegment}
                selectedRowStatus={selectedRowStatus}
              />
            ) : (
              <MetadataSection label="Selection">
                <MetadataRow
                  label="Row"
                  value={selectedDocumentSegment ? String(selectedDocumentSegment.ordinal) : "--"}
                />
                <MetadataRow label="Status" value={selectedRowStatus ?? "--"} />
                <MetadataRow label="String ID" value={selectedDocumentSegment?.stringId ?? "--"} />
                <MetadataRow
                  label="Join"
                  value={
                    selectedDocumentSegment?.joinAllowedWithNext
                      ? "Join next available"
                      : (selectedDocumentSegment?.joinBlockedReason ?? "Select a row")
                  }
                />
              </MetadataSection>
            )}
          </>
        ) : tm ? (
          <>
            <MetadataSection label="Translation Memory">
              <MetadataRow label="Name" value={tm.name ?? "--"} />
              <MetadataRow label="Source Lang" value={tm.sourceLang ?? "--"} />
              <MetadataRow label="Targets" value={tm.targetLangs?.join(", ") ?? "--"} />
              <MetadataRow label="TM ID" value={tm.id ?? "--"} />
            </MetadataSection>
            <MetadataSection label="Selection">
              <MetadataRow label="Entry ID" value={selectedTmUnit?.stringId ?? "--"} />
              <MetadataRow label="Source" value={selectedTmUnit?.sourceSeg ?? "Select a TM row"} />
              <MetadataRow
                label="Target"
                value={selectedTmUnit?.variants?.[0]?.targetSeg ?? "--"}
              />
            </MetadataSection>
          </>
        ) : (
          <div className="scaffold-message">
            Open a document or a translation memory to see its metadata.
          </div>
        )}
      </div>
    </ScrollContainer>
  );
}

function DocumentMetadataEditor({
  documentContext,
  referenceData,
  selectedDocumentSegment,
  selectedRowStatus,
}: {
  documentContext: DocumentContext;
  referenceData: DocumentReferenceDataSummary | undefined;
  selectedDocumentSegment: DocumentSegmentSummary;
  selectedRowStatus: string | null;
}) {
  const queryClient = useQueryClient();
  const annotationQuery = useGetDocumentSegmentAnnotation(
    documentContext.projectId,
    documentContext.documentId,
    selectedDocumentSegment.segmentationId ?? "",
    selectedDocumentSegment.segmentId ?? "",
    {
      query: {
        enabled:
          Boolean(selectedDocumentSegment.segmentationId) &&
          Boolean(selectedDocumentSegment.segmentId),
        staleTime: 30_000,
      },
    }
  );
  const updateAnnotationMutation = useUpdateDocumentSegmentAnnotation();

  return (
    <>
      <MetadataSection label="Selection">
        <MetadataRow label="Row" value={String(selectedDocumentSegment.ordinal ?? "--")} />
        <MetadataRow label="Status" value={selectedRowStatus ?? "--"} />
        <MetadataRow label="String ID" value={selectedDocumentSegment.stringId ?? "--"} />
        <MetadataRow
          label="Join"
          value={
            selectedDocumentSegment.joinAllowedWithNext
              ? "Join next available"
              : (selectedDocumentSegment.joinBlockedReason ?? "Join unavailable")
          }
        />
      </MetadataSection>

      <MetadataSection label="Segment Metadata">
        {annotationQuery.isLoading ? (
          <p className="metadata-editor__message">Loading metadata…</p>
        ) : null}
        {annotationQuery.error instanceof Error ? (
          <p className="metadata-editor__message metadata-editor__message--error">
            {annotationQuery.error.message}
          </p>
        ) : null}
        {updateAnnotationMutation.error instanceof Error ? (
          <p className="metadata-editor__message metadata-editor__message--error">
            {updateAnnotationMutation.error.message}
          </p>
        ) : null}
        {annotationQuery.data?.data ? (
          <LoadedDocumentMetadataEditor
            annotation={annotationQuery.data.data}
            documentContext={documentContext}
            queryClient={queryClient}
            referenceData={referenceData}
            selectedDocumentSegment={selectedDocumentSegment}
            updateAnnotationMutation={updateAnnotationMutation}
          />
        ) : null}
      </MetadataSection>
    </>
  );
}

function LoadedDocumentMetadataEditor({
  annotation,
  documentContext,
  queryClient,
  referenceData,
  selectedDocumentSegment,
  updateAnnotationMutation,
}: {
  annotation: DocumentSegmentAnnotationSummary;
  documentContext: DocumentContext;
  queryClient: ReturnType<typeof useQueryClient>;
  referenceData: DocumentReferenceDataSummary | undefined;
  selectedDocumentSegment: DocumentSegmentSummary;
  updateAnnotationMutation: ReturnType<typeof useUpdateDocumentSegmentAnnotation>;
}) {
  const [draft, setDraft] = useState<AnnotationDraft>(() => annotationToDraft(annotation));
  const [savedDraft, setSavedDraft] = useState<AnnotationDraft>(() =>
    annotationToDraft(annotation)
  );

  const sceneOptions = useMemo(
    () =>
      mergeCurrentOption(
        referenceData?.scenes?.map((scene) => scene.name).filter(isNonEmptyString) ?? [],
        draft.scene
      ),
    [draft.scene, referenceData?.scenes]
  );
  const characterOptions = useMemo(
    () =>
      mergeCurrentOption(
        referenceData?.characters?.map((character) => character.name).filter(isNonEmptyString) ??
          [],
        draft.speaker,
        draft.listener
      ),
    [draft.listener, draft.speaker, referenceData?.characters]
  );

  const saveDisabled =
    updateAnnotationMutation.isPending || !annotationDraftChanged(draft, savedDraft);

  async function handleSave() {
    if (saveDisabled) {
      return;
    }

    const response = await updateAnnotationMutation.mutateAsync({
      data: draftToCommand(draft),
      documentId: documentContext.documentId,
      projectId: documentContext.projectId,
      segmentationId: selectedDocumentSegment.segmentationId ?? "",
      segmentId: selectedDocumentSegment.segmentId ?? "",
    });

    const nextDraft = annotationToDraft(response.data);
    setDraft(nextDraft);
    setSavedDraft(nextDraft);
    await queryClient.invalidateQueries({
      queryKey: getGetDocumentSegmentAnnotationQueryKey(
        documentContext.projectId,
        documentContext.documentId,
        selectedDocumentSegment.segmentationId ?? "",
        selectedDocumentSegment.segmentId ?? ""
      ),
    });
  }

  return (
    <div className="metadata-editor">
      <MetadataSelectField
        label="Scene"
        onChange={(value) => setDraft((current) => ({ ...current, scene: value }))}
        options={sceneOptions}
        value={draft.scene}
      />
      <MetadataSelectField
        label="Speaker"
        onChange={(value) => setDraft((current) => ({ ...current, speaker: value }))}
        options={characterOptions}
        value={draft.speaker}
      />
      <MetadataSelectField
        label="Listener"
        onChange={(value) => setDraft((current) => ({ ...current, listener: value }))}
        options={characterOptions}
        value={draft.listener}
      />
      <MetadataInputField
        label="Politeness"
        onChange={(value) => setDraft((current) => ({ ...current, politeness: value }))}
        placeholder="formal"
        value={draft.politeness}
      />
      <MetadataInputField
        label="Period"
        onChange={(value) => setDraft((current) => ({ ...current, period: value }))}
        placeholder="contemporary"
        value={draft.period}
      />
      <MetadataInputField
        label="Labels"
        onChange={(value) => setDraft((current) => ({ ...current, labelsText: value }))}
        placeholder="critical, finance"
        value={draft.labelsText}
      />
      <div className="metadata-editor__actions">
        <button
          className="dialog-button dialog-button--ghost"
          disabled={saveDisabled}
          onClick={() => setDraft(savedDraft)}
          type="button"
        >
          Reset
        </button>
        <button
          className="dialog-button dialog-button--primary"
          disabled={saveDisabled}
          onClick={() => void handleSave()}
          type="button"
        >
          {updateAnnotationMutation.isPending ? "Saving…" : "Save metadata"}
        </button>
      </div>
    </div>
  );
}

function MetadataInputField({
  label,
  onChange,
  placeholder,
  value,
}: {
  label: string;
  onChange: (value: string) => void;
  placeholder?: string;
  value: string;
}) {
  return (
    <label className="metadata-editor__field">
      <span>{label}</span>
      <input
        onChange={(event) => onChange(event.target.value)}
        placeholder={placeholder}
        value={value}
      />
    </label>
  );
}

function MetadataSelectField({
  label,
  onChange,
  options,
  value,
}: {
  label: string;
  onChange: (value: string) => void;
  options: string[];
  value: string;
}) {
  return (
    <label className="metadata-editor__field">
      <span>{label}</span>
      <select onChange={(event) => onChange(event.target.value)} value={value}>
        <option value="">--</option>
        {options.map((option) => (
          <option key={option} value={option}>
            {option}
          </option>
        ))}
      </select>
    </label>
  );
}

function annotationToDraft(annotation: DocumentSegmentAnnotationSummary): AnnotationDraft {
  return {
    labelsText: (annotation.labels ?? []).join(", "),
    listener: annotation.listener ?? "",
    period: annotation.period ?? "",
    politeness: annotation.politeness ?? "",
    scene: annotation.scene ?? "",
    speaker: annotation.speaker ?? "",
  };
}

function draftToCommand(draft: AnnotationDraft): UpdateDocumentSegmentAnnotationCommand {
  const labels = draft.labelsText
    .split(",")
    .map((value) => value.trim())
    .filter(Boolean);

  return {
    labels,
    listener: emptyToUndefined(draft.listener),
    period: emptyToUndefined(draft.period),
    politeness: emptyToUndefined(draft.politeness),
    scene: emptyToUndefined(draft.scene),
    speaker: emptyToUndefined(draft.speaker),
  };
}

function annotationDraftChanged(next: AnnotationDraft, current: AnnotationDraft): boolean {
  return JSON.stringify(normalizeDraft(next)) !== JSON.stringify(normalizeDraft(current));
}

function normalizeDraft(draft: AnnotationDraft): AnnotationDraft {
  return {
    labelsText: normalizeLabelsText(draft.labelsText),
    listener: draft.listener.trim(),
    period: draft.period.trim(),
    politeness: draft.politeness.trim(),
    scene: draft.scene.trim(),
    speaker: draft.speaker.trim(),
  };
}

function normalizeLabelsText(value: string): string {
  return value
    .split(",")
    .map((part) => part.trim())
    .filter(Boolean)
    .join(", ");
}

function emptyToUndefined(value: string): string | undefined {
  const trimmed = value.trim();
  return trimmed.length > 0 ? trimmed : undefined;
}

function mergeCurrentOption(options: string[], ...currentValues: string[]): string[] {
  const merged = new Set(options);
  for (const value of currentValues) {
    if (value.trim().length > 0) {
      merged.add(value.trim());
    }
  }
  return Array.from(merged).sort((left, right) =>
    left.localeCompare(right, undefined, { sensitivity: "base" })
  );
}

function isNonEmptyString(value: string | undefined): value is string {
  return Boolean(value && value.trim().length > 0);
}
