#!/bin/sh
set -eu

DESKTOP_GENERATED="src/api/generated/desktop-bundle.ts"

if [ ! -f "${DESKTOP_GENERATED}" ]; then
  echo "Missing generated desktop client: ${DESKTOP_GENERATED}" >&2
  exit 1
fi

if rg -n '"/blobs/|getBlob|putBlob|headBlob' "${DESKTOP_GENERATED}" >/dev/null 2>&1; then
  echo "Desktop generated client still exposes hidden /blobs transport endpoints" >&2
  exit 1
fi

if ! rg -n 'blob-transfers' "${DESKTOP_GENERATED}" >/dev/null 2>&1; then
  echo "Desktop generated client does not include blob transfer issuance endpoints" >&2
  exit 1
fi
