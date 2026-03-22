package com.catnib.poc.realtime.dto;

import java.util.List;

/**
 * Payload for translation-unit-created realtime events.
 *
 * @param tmId parent translation memory identifier
 * @param tuId created translation unit identifier
 * @param sourceLang BCP-47 source language code
 * @param sourceSeg source segment text
 * @param variants created target variants
 */
public record TranslationUnitCreatedPayload(
    String tmId, String tuId, String sourceLang, String sourceSeg, List<Variant> variants)
    implements RealtimePayload {

  /** Created target-language variant. */
  public record Variant(String targetLang, String targetSeg) {}
}
