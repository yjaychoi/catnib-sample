package com.catnib.poc.realtime.dto;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/** Typed payload families carried inside the realtime envelope. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "payloadType")
@JsonSubTypes({
  @JsonSubTypes.Type(
      value = TranslationUnitCreatedPayload.class,
      name = "TRANSLATION_UNIT_CREATED"),
  @JsonSubTypes.Type(value = ProjectRealtimePayload.class, name = "PROJECT_UPDATED"),
  @JsonSubTypes.Type(value = DocumentRealtimePayload.class, name = "DOCUMENT_UPDATED")
})
public sealed interface RealtimePayload
    permits TranslationUnitCreatedPayload, ProjectRealtimePayload, DocumentRealtimePayload {}
