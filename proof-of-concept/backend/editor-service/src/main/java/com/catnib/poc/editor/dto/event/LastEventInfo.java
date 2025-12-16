package com.catnib.poc.editor.dto.event;

import com.catnib.poc.common.event.DomainEvent;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Map;
import org.jspecify.annotations.Nullable;

@Schema(description = "The last event received from the event bus")
public record LastEventInfo(
    @Schema(description = "Type of the event", example = "EchoEvent") @Nullable String eventType,
    @Schema(description = "ID of the aggregate that produced the event", example = "test")
        @Nullable String aggregateId,
    @Schema(description = "When the event occurred", example = "2024-12-12T10:00:00Z")
        @Nullable Instant timestamp,
    @Schema(description = "Event-specific data") @Nullable Map<String, Object> payload) {

  /** Returns an empty response when no event has been received yet. */
  public static LastEventInfo empty() {
    return new LastEventInfo(null, null, null, null);
  }

  /** Creates a response from a domain event. */
  public static LastEventInfo from(DomainEvent event) {
    return new LastEventInfo(
        event.eventType(), event.aggregateId(), event.timestamp(), event.payload());
  }
}
