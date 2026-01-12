package com.catnib.poc.realtime.dto;

import java.time.Instant;
import java.util.List;

/**
 * WebSocket message for translation unit creation events.
 *
 * <p>Sent to subscribers of {@code /topic/tm/{tmId}} when a new TU is created.
 *
 * @param timestamp when the event occurred
 * @param tmId ID of the parent translation memory
 * @param tuId ID of the created translation unit
 * @param sourceLang BCP-47 source language code
 * @param sourceSeg source segment text
 * @param variants target language variants
 */
public record TranslationUnitCreatedMessage(
    Instant timestamp,
    String tmId,
    String tuId,
    String sourceLang,
    String sourceSeg,
    List<Variant> variants)
    implements RealtimeMessage {

  /**
   * A target language variant.
   *
   * @param targetLang BCP-47 target language code
   * @param targetSeg target segment text
   */
  public record Variant(String targetLang, String targetSeg) {}
}
