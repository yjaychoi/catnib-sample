#!/bin/sh
set -eu

DESKTOP_GENERATED="src/api/generated/desktop-bundle.ts"
DESKTOP_INDEX="src/api/generated/index-desktop.ts"
DESKTOP_EDITOR_ADAPTER="src/api/desktop/editor-service.ts"
DESKTOP_TM_ADAPTER="src/api/desktop/tm-service.ts"
DESKTOP_DOCUMENT_IO_ADAPTER="src/api/desktop/document-io-service.ts"
DESKTOP_REALTIME_ADAPTER="src/api/desktop/realtime-service.ts"

if [ ! -f "${DESKTOP_GENERATED}" ]; then
  echo "Missing generated desktop client: ${DESKTOP_GENERATED}" >&2
  exit 1
fi

for adapter in \
  "${DESKTOP_INDEX}" \
  "${DESKTOP_EDITOR_ADAPTER}" \
  "${DESKTOP_TM_ADAPTER}" \
  "${DESKTOP_DOCUMENT_IO_ADAPTER}" \
  "${DESKTOP_REALTIME_ADAPTER}"
do
  if [ ! -f "${adapter}" ]; then
    echo "Missing desktop adapter surface: ${adapter}" >&2
    exit 1
  fi
done

if rg -n '"/blobs/|getBlob|putBlob|headBlob' "${DESKTOP_GENERATED}" >/dev/null 2>&1; then
  echo "Desktop generated client still exposes hidden /blobs transport endpoints" >&2
  exit 1
fi

if ! rg -n 'blob-transfers' "${DESKTOP_GENERATED}" >/dev/null 2>&1; then
  echo "Desktop generated client does not include blob transfer issuance endpoints" >&2
  exit 1
fi

if ! rg -n 'BlobTransferDescriptorResponse|MultipartCreateDescriptorResponse' "${DESKTOP_GENERATED}" >/dev/null 2>&1; then
  echo "Desktop generated client does not expose descriptor-oriented blob transfer schema names" >&2
  exit 1
fi

if rg -n 'BlobTransferIssueResponse|MultipartCreateIssueResponse' "${DESKTOP_GENERATED}" >/dev/null 2>&1; then
  echo "Desktop generated client still exposes stale *IssueResponse schema names" >&2
  exit 1
fi

if rg -n 'export \* as (documentIoService|tmService|realtimeService) from "\./desktop-bundle"' "${DESKTOP_INDEX}" >/dev/null 2>&1; then
  echo "Desktop index still maps service namespaces directly to the monolithic desktop bundle" >&2
  exit 1
fi
