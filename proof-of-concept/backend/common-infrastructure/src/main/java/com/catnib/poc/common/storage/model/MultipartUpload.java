package com.catnib.poc.common.storage.model;

/** Handle for a multipart upload operation. */
public record MultipartUpload(String uploadId, BlobKey key) {}
