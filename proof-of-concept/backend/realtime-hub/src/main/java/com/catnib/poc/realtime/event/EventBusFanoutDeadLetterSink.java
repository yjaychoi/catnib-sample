package com.catnib.poc.realtime.event;

import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.contracts.events.TranslationUnitFanoutDeadLetterEvent;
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
  public void publish(TranslationUnitFanoutDeadLetterEvent event) {
    eventBus.publish(event);
  }
}
