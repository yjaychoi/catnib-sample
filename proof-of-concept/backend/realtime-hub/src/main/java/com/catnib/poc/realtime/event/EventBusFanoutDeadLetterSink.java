package com.catnib.poc.realtime.event;

import com.catnib.poc.contracts.events.RealtimeFanoutDeadLetterEvent;
import com.catnib.poc.platform.SaasCondition;
import com.catnib.poc.platform.event.EventBus;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Service;

/** SaaS dead-letter sink that republishes terminal fan-out failures onto the EventBus. */
@Service
@Conditional(SaasCondition.class)
public class EventBusFanoutDeadLetterSink implements FanoutDeadLetterSink {

  private final EventBus eventBus;

  public EventBusFanoutDeadLetterSink(EventBus eventBus) {
    this.eventBus = eventBus;
  }

  @Override
  public void publish(RealtimeFanoutDeadLetterEvent event) {
    eventBus.publish(event);
  }
}
