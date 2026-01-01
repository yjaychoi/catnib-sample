package com.catnib.poc.common.storage.model;

/** ETag for a completed part in a multipart upload. */
public record PartETag(int partNumber, String etag) {}
