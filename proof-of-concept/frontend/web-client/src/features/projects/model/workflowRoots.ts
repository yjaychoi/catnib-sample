export function workflowInstanceKey(
  documentId: string | undefined,
  stepId: string | undefined
): string {
  return `${documentId ?? "document"}:${stepId ?? "source"}`;
}
