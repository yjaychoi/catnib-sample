package com.catnib.poc.editor.domain.document;

/** One canonical source token over persisted document branch text. */
public record DocumentSourceToken(String tokenId, String value, int startOffset, int endOffset) {}
