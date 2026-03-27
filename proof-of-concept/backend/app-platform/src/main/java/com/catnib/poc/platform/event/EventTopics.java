package com.catnib.poc.platform.event;

import com.google.common.base.CaseFormat;
import com.google.protobuf.Message;

/**
 * Utility for deriving Kafka topic names from protobuf event classes.
 *
 * <p>Topic naming follows schema-registry-friendly conventions:
 *
 * <ul>
 *   <li>{@code TranslationUnitCreatedEvent} → {@code catnib.events.translation-unit-created}
 *   <li>{@code DocumentUpdatedEvent} → {@code catnib.events.document-updated}
 * </ul>
 */
public final class EventTopics {

  private static final String PREFIX = "catnib.events.";

  private EventTopics() {}

  /**
   * Derives Kafka topic name from a protobuf message class.
   *
   * @param eventClass the protobuf event class
   * @return the topic name (e.g., "catnib.events.translation-unit-created")
   */
  public static String topicFor(Class<? extends Message> eventClass) {
    String simpleName = eventClass.getSimpleName();
    // Remove "Event" suffix if present
    if (simpleName.endsWith("Event")) {
      simpleName = simpleName.substring(0, simpleName.length() - 5);
    }
    // Convert CamelCase to kebab-case
    String kebab = CaseFormat.UPPER_CAMEL.to(CaseFormat.LOWER_HYPHEN, simpleName);
    return PREFIX + kebab;
  }
}
