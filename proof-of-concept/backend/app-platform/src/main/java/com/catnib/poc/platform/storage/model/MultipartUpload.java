package com.catnib.poc.platform.storage.model;

/** Handle for a multipart upload operation. */
public record MultipartUpload(String uploadId, BlobKey key) {}
