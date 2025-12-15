package com.catnib.poc.editor.usecase.event;

import com.catnib.poc.common.event.DomainEvent;
import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.editor.dto.event.PublishEventCommand;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Use case for publishing events to the event bus. */
@Service
public class PublishEvent {

  private static final String TOPIC = "poc.eventbus.echo";

  private final EventBus eventBus;

  public PublishEvent(EventBus eventBus) {
    this.eventBus = eventBus;
  }

  public void execute(PublishEventCommand command) {
    String message = command.message() != null ? command.message() : "";
    DomainEvent event = DomainEvent.of("EchoEvent", "test", Map.of("message", message));
    eventBus.publish(TOPIC, event);
  }
}
