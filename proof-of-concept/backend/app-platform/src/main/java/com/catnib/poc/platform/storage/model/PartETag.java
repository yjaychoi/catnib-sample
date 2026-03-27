package com.catnib.poc.platform.storage.model;

/** ETag for a completed part in a multipart upload. */
public record PartETag(int partNumber, String etag) {}
