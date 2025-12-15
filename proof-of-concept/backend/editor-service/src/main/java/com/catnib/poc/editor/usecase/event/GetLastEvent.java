package com.catnib.poc.editor.usecase.event;

import com.catnib.poc.common.event.DomainEvent;
import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.editor.dto.event.LastEventData;
import jakarta.annotation.PostConstruct;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/** Use case for retrieving the last event received from the event bus. */
@Service
public class GetLastEvent {

  private static final String TOPIC = "poc.eventbus.echo";

  private final EventBus eventBus;
  private final AtomicReference<@Nullable DomainEvent> lastEvent = new AtomicReference<>();

  public GetLastEvent(EventBus eventBus) {
    this.eventBus = eventBus;
  }

  @PostConstruct
  void subscribe() {
    try {
      this.eventBus.subscribe(TOPIC, lastEvent::set);
    } catch (Exception ex) {
      // swallow to avoid startup failure if Kafka is unavailable
    }
  }

  public LastEventData execute() {
    DomainEvent event = lastEvent.get();
    if (event == null) {
      return LastEventData.empty();
    }
    return LastEventData.from(event);
  }
}
