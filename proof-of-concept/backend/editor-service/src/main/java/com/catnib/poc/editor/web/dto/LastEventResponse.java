package com.catnib.poc.editor.web.dto;

import com.catnib.poc.common.event.DomainEvent;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Response DTO for the last received event. */
public record LastEventResponse(
        @Nullable String eventType,
        @Nullable String aggregateId,
        @Nullable String timestamp,
        @Nullable Map<String, Object> payload) {
    /** Creates an empty response when no event has been received. */
    public static LastEventResponse empty() {
        return new LastEventResponse(null, null, null, null);
    }

    /** Creates a response from a domain event. */
    public static LastEventResponse fromEvent(DomainEvent event) {
        return new LastEventResponse(
                event.eventType(),
                event.aggregateId(),
                event.timestamp().toString(),
                event.payload());
    }
}
