package com.catnib.poc.editor.web;

import com.catnib.poc.editor.event.EventBus;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import jakarta.annotation.PostConstruct;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/events")
class EventBusController {

    private static final String TOPIC = "poc.eventbus.echo";

    private final EventBus eventBus;
    private final AtomicReference<String> lastPayload = new AtomicReference<>(null);

    EventBusController(EventBus eventBus) {
        this.eventBus = eventBus;
    }

    @PostConstruct
    void subscribe() {
        try {
            this.eventBus.subscribe(TOPIC, lastPayload::set);
        } catch (Exception ex) {
            // swallow to avoid startup failure if Kafka is unavailable; endpoint publish
            // will still work
        }
    }

    @PostMapping("/publish")
    ResponseEntity<Void> publish(@RequestBody Map<String, String> payload) {
        String message = payload.getOrDefault("message", "");
        eventBus.publish(TOPIC, message);
        return ResponseEntity.accepted().build();
    }

    @GetMapping("/last")
    ResponseEntity<Map<String, String>> last() {
        String value = lastPayload.get();
        return ResponseEntity.ok(Map.of("message", value == null ? "" : value));
    }
}
