package com.catnib.poc.realtime.dto;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.time.Instant;

/**
 * Sealed interface for all WebSocket message types.
 *
 * <p>Provides type-safe messaging over STOMP WebSockets to React frontend. Each subtype represents
 * a specific event type with strongly-typed fields.
 *
 * <p>Jackson polymorphism via {@code @type} property enables frontend to discriminate message
 * types.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
  @JsonSubTypes.Type(value = TranslationUnitCreatedMessage.class, name = "TRANSLATION_UNIT_CREATED")
})
public sealed interface RealtimeMessage permits TranslationUnitCreatedMessage {

  /** Timestamp when the event occurred. */
  Instant timestamp();
}
