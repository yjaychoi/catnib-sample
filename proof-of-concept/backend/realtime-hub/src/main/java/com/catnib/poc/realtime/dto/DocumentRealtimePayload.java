package com.catnib.poc.realtime.dto;

/**
 * Placeholder document payload family reserved for future editor-owned document realtime events.
 */
public record DocumentRealtimePayload(String documentId, String changeSummary)
    implements RealtimePayload {}
