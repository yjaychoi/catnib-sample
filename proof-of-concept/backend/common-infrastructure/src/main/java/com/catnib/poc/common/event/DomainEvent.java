package com.catnib.poc.common.event;

import java.time.Instant;
import java.util.Map;

/**
 * Represents a domain event that can be published and consumed via the
 * EventBus.
 * 
 * <p>
 * This record provides a structured format for events, enabling type-safe
 * serialization/deserialization across both in-memory (desktop) and Kafka
 * (SaaS) transports.
 *
 * @param eventType   the type/name of the event (e.g., "ProjectCreated",
 *                    "SegmentTranslated")
 * @param aggregateId the ID of the aggregate that produced this event
 * @param timestamp   when the event occurred
 * @param payload     additional event-specific data as key-value pairs
 */
public record DomainEvent(
        String eventType,
        String aggregateId,
        Instant timestamp,
        Map<String, Object> payload) {
    /**
     * Creates a new DomainEvent with the current timestamp.
     *
     * @param eventType   the type/name of the event
     * @param aggregateId the ID of the aggregate
     * @param payload     additional event data
     * @return a new DomainEvent instance
     */
    public static DomainEvent of(String eventType, String aggregateId, Map<String, Object> payload) {
        return new DomainEvent(eventType, aggregateId, Instant.now(), payload);
    }
}
