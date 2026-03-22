package com.catnib.poc.realtime.event;

import com.catnib.poc.contracts.events.RealtimeFanoutDeadLetterEvent;

/** Terminal sink for realtime fan-out failures. */
public interface FanoutDeadLetterSink {

  /** Publishes or persists a terminal dead-letter record for later triage or replay. */
  void publish(RealtimeFanoutDeadLetterEvent event) throws Exception;
}
