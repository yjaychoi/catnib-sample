package com.catnib.poc.realtime.dto;

/** Placeholder project payload family reserved for future editor-owned project realtime events. */
public record ProjectRealtimePayload(String projectId, String changeSummary)
    implements RealtimePayload {}
