package com.catnib.poc.common.storage.model;

import java.net.URL;

/** Presigned URL for uploading a part in a multipart upload. */
public record PresignedPart(URL url, int partNumber) {}
