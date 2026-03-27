package com.catnib.poc.realtime.dto;

import com.catnib.poc.platform.authz.ResourceType;
import java.time.Instant;

/**
 * Generic websocket envelope for realtime resource events.
 *
 * @param type canonical event type
 * @param timestamp event timestamp
 * @param resourceType owning resource type for routing/authz
 * @param resourceId owning resource identifier
 * @param payload typed event payload
 */
public record RealtimeMessage(
    RealtimeEventType type,
    Instant timestamp,
    ResourceType resourceType,
    String resourceId,
    RealtimePayload payload) {}
