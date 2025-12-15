package com.catnib.poc.editor.web;

import com.catnib.poc.common.event.DomainEvent;
import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.editor.web.dto.LastEventResponse;
import com.catnib.poc.editor.web.dto.PublishEventRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.PostConstruct;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for event bus operations.
 *
 * <p>Provides endpoints for publishing events and retrieving the last received event. Used to
 * demonstrate and test event bus functionality (InMemory for desktop, Kafka for SaaS).
 */
@RestController
@RequestMapping("/api/v1/events")
@Tag(name = "Events", description = "Event bus operations for testing and monitoring")
public class EventBusController {

  private static final String TOPIC = "poc.eventbus.echo";

  private final EventBus eventBus;
  private final AtomicReference<@Nullable DomainEvent> lastEvent = new AtomicReference<>();

  EventBusController(EventBus eventBus) {
    this.eventBus = eventBus;
  }

  @PostConstruct
  void subscribe() {
    try {
      this.eventBus.subscribe(TOPIC, lastEvent::set);
    } catch (Exception ex) {
      // swallow to avoid startup failure if Kafka is unavailable; endpoint publish
      // will still work
    }
  }

  @Operation(
      operationId = "publishApiV1Event",
      summary = "Publish an event",
      description =
          "Publishes an event to the event bus. In desktop mode, uses an in-memory "
              + "event bus. In SaaS mode, publishes to Kafka. The event is echoed back "
              + "and can be retrieved via the GET /last endpoint.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "202",
        description = "Event accepted for publishing",
        content = @Content)
  })
  @PostMapping("/publish")
  ResponseEntity<Void> publish(@RequestBody PublishEventRequest request) {
    String message = request.message() != null ? request.message() : "";
    DomainEvent event = DomainEvent.of("EchoEvent", "test", Map.of("message", message));
    eventBus.publish(TOPIC, event);
    return ResponseEntity.accepted().build();
  }

  @Operation(
      operationId = "getApiV1LastEvent",
      summary = "Get the last event",
      description =
          "Retrieves the last event received on the event bus. Returns null values "
              + "if no event has been received yet. This is useful for verifying "
              + "that the event bus is functioning correctly.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Last event retrieved (may have null fields if no event received)",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = LastEventResponse.class)))
  })
  @GetMapping("/last")
  LastEventResponse last() {
    DomainEvent event = lastEvent.get();
    if (event == null) {
      return LastEventResponse.empty();
    }
    return LastEventResponse.fromEvent(event);
  }
}
