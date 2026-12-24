import { startTransition } from "react";
import { useQueryClient } from "@tanstack/react-query";
import {
  documentIoService,
  type DocumentImportSummary,
  useCreateProjectDocumentImport,
  type DocumentSummary,
} from "../../api/generated";
import {
  BlobTransferExecutionError,
  createBlobTransferClient,
  normalizeBlobTransferDescriptor,
} from "../../api/storage/blobTransferClient";

const blobTransferClient = createBlobTransferClient();

type UseImportWorkflowOptions = {
  importFiles: File[];
  importSourceLang: string;
  importTargetLang: string;
  onImportFailure: (message: string) => void;
  onImportSuccess: (
    documents: Array<
      Pick<DocumentSummary, "id" | "name" | "sourceLang"> & {
        initialTranslationStepId?: string | null;
        workflowLabel?: string | null;
      }
    >
  ) => void;
  projectId: string | null;
};

export function useImportWorkflow({
  importFiles,
  importSourceLang,
  importTargetLang,
  onImportFailure,
  onImportSuccess,
  projectId,
}: UseImportWorkflowOptions) {
  const queryClient = useQueryClient();
  const importUploadMutation = documentIoService.useIssueProjectDocumentImportUpload();
  const createDocumentImportMutation = useCreateProjectDocumentImport();

  async function handleImportSubmit() {
    if (projectId == null || importFiles.length === 0 || importTargetLang.trim().length === 0) {
      return;
    }

    try {
      const importedDocuments: Array<
        Pick<DocumentSummary, "id" | "name" | "sourceLang"> & {
          initialTranslationStepId?: string | null;
          workflowLabel?: string | null;
        }
      > = [];

      for (const file of importFiles) {
        const documentName = importDocumentName(file);
        const blobPath = buildImportBlobPath(documentName);
        const contentType = file.type || "application/octet-stream";

        const uploadResponse = await importUploadMutation.mutateAsync({
          data: {
            blobPath,
            contentLength: file.size,
            contentType,
          },
          projectId,
        });

        if (!uploadResponse.data.descriptor) {
          throw new Error("Import upload descriptor was missing from the control-plane response");
        }

        await blobTransferClient.execute(
          normalizeBlobTransferDescriptor(uploadResponse.data.descriptor ?? {}),
          {
            body: file,
            retries: 1,
          }
        );

        const createResponse = await createDocumentImportMutation.mutateAsync({
          data: {
            blobPath,
            documentName,
            sourceLang: importSourceLang.trim(),
            targetLang: importTargetLang.trim(),
          },
          projectId,
        });

        importedDocuments.push({
          id: createResponse.data.documentId,
          initialTranslationStepId: createResponse.data.initialTranslationStepId,
          name: documentName,
          sourceLang: createResponse.data.sourceLang,
          workflowLabel: workflowLabel(createResponse.data, importTargetLang.trim()),
        });
      }

      await Promise.all([
        queryClient.invalidateQueries({
          queryKey: ["project-documents", projectId],
        }),
        queryClient.invalidateQueries({
          queryKey: ["projects"],
        }),
      ]);

      startTransition(() => {
        onImportSuccess(importedDocuments);
      });
    } catch (error) {
      if (error instanceof BlobTransferExecutionError) {
        onImportFailure(error.message);
        return;
      }

      onImportFailure(error instanceof Error ? error.message : "Import failed");
    }
  }

  return {
    handleImportSubmit,
    importPending: importUploadMutation.isPending || createDocumentImportMutation.isPending,
  };
}

function workflowLabel(importSummary: DocumentImportSummary, targetLang: string): string | null {
  if (!importSummary.sourceLang) {
    return null;
  }
  return `${importSummary.sourceLang} > ${targetLang}`;
}

function buildImportBlobPath(fileName: string): string {
  return `incoming/${Date.now()}-${fileName.replace(/[^a-zA-Z0-9._-]+/g, "-")}`;
}

function importDocumentName(file: File): string {
  const relativePath =
    "webkitRelativePath" in file && typeof file.webkitRelativePath === "string"
      ? file.webkitRelativePath
      : "";
  return relativePath.trim().length > 0 ? relativePath : file.name;
}
