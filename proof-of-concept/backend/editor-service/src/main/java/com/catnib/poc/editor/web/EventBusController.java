package com.catnib.poc.editor.web;

import com.catnib.poc.common.event.DomainEvent;
import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.editor.web.dto.LastEventResponse;
import com.catnib.poc.editor.web.dto.PublishEventRequest;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.annotation.PostConstruct;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for event bus operations.
 *
 * <p>Provides endpoints for publishing events and retrieving the last received event.
 */
@RestController
@RequestMapping("/api/v1/events")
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

    @Operation(operationId = "publishApiV1Event")
    @PostMapping("/publish")
    ResponseEntity<Void> publish(@RequestBody PublishEventRequest request) {
        String message = request.message() != null ? request.message() : "";
        DomainEvent event = DomainEvent.of("EchoEvent", "test", Map.of("message", message));
        eventBus.publish(TOPIC, event);
        return ResponseEntity.accepted().build();
    }

    @Operation(operationId = "getApiV1LastEvent")
    @GetMapping("/last")
    LastEventResponse last() {
        DomainEvent event = lastEvent.get();
        if (event == null) {
            return LastEventResponse.empty();
        }
        return LastEventResponse.fromEvent(event);
    }
}
