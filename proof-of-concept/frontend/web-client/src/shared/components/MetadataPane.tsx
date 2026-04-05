import type { ReactNode } from "react";
import type { DocumentEditorBootstrap, DocumentSegmentSummary } from "../../api/generated";
import type {
  TranslationMemorySummary,
  TranslationUnitSummary,
} from "../../features/tm/model/tmTypes";
import { ScrollContainer } from "./ScrollContainer";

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
  selectedDocumentSegment,
  selectedTmUnit,
  tm,
}: {
  documentBootstrap: DocumentEditorBootstrap | null;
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
              <MetadataRow
                label="Segments"
                value={String(documentBootstrap.activeSegmentation?.segmentCount ?? 0)}
              />
            </MetadataSection>
            <MetadataSection label="Selection">
              <MetadataRow
                label="Row"
                value={selectedDocumentSegment ? String(selectedDocumentSegment.ordinal) : "--"}
              />
              <MetadataRow
                label="Status"
                value={selectedDocumentSegment?.status ?? "Read-only in OKP4"}
              />
              <MetadataRow label="String ID" value={selectedDocumentSegment?.stringId ?? "--"} />
            </MetadataSection>
            <MetadataSection label="Reference Data">
              <MetadataRow
                label="Scenes"
                value={String(documentBootstrap.referenceData?.scenes?.length ?? 0)}
              />
              <MetadataRow
                label="Characters"
                value={String(documentBootstrap.referenceData?.characters?.length ?? 0)}
              />
              <MetadataRow
                label="Relationships"
                value={String(documentBootstrap.referenceData?.relationships?.length ?? 0)}
              />
            </MetadataSection>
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
            Right-pane metadata is active in OKP4. Open a document or TM tab to populate it.
          </div>
        )}
      </div>
    </ScrollContainer>
  );
}
