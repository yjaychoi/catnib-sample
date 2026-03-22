#!/bin/sh
set -eu

BUCKET_NAME="catnib-blobs"
ENDPOINT_URL="${AWS_ENDPOINT_URL:-http://localstack:4566}"

awslocal s3 mb "s3://${BUCKET_NAME}" --endpoint-url "${ENDPOINT_URL}" >/dev/null 2>&1 || true

cat <<'JSON' >/tmp/catnib-s3-cors.json
{
  "CORSRules": [
    {
      "AllowedOrigins": [
        "http://localhost:5173",
        "http://127.0.0.1:5173"
      ],
      "AllowedMethods": [
        "GET",
        "PUT",
        "POST",
        "DELETE",
        "HEAD"
      ],
      "AllowedHeaders": [
        "*"
      ],
      "ExposeHeaders": [
        "ETag",
        "x-amz-request-id",
        "x-amz-id-2"
      ],
      "MaxAgeSeconds": 3000
    }
  ]
}
JSON

awslocal s3api put-bucket-cors \
  --bucket "${BUCKET_NAME}" \
  --endpoint-url "${ENDPOINT_URL}" \
  --cors-configuration file:///tmp/catnib-s3-cors.json
