package com.catnib.poc.realtime.dto;

/** Canonical websocket event types carried by the realtime envelope. */
public enum RealtimeEventType {
  TRANSLATION_UNIT_CREATED,
  PROJECT_UPDATED,
  DOCUMENT_UPDATED
}
