package com.catnib.poc.platform.storage.model;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Result of a list operation with pagination support.
 *
 * @param keys List of blob keys matching the prefix
 * @param continuationToken Opaque token for fetching the next page (null if no more pages)
 * @param isTruncated True if there are more results available
 */
public record ListResult(
    List<BlobKey> keys, @Nullable String continuationToken, boolean isTruncated) {}
