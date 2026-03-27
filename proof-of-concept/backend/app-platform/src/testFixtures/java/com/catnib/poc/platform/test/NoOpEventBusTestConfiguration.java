package com.catnib.poc.platform.test;

import com.catnib.poc.platform.event.EventBus;
import com.google.protobuf.Message;
import java.util.function.Consumer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/** Scoped no-op {@link EventBus} support for tests that explicitly opt out of Kafka. */
@TestConfiguration
public class NoOpEventBusTestConfiguration {

  @Bean
  EventBus noOpEventBus() {
    return new EventBus() {
      @Override
      public <E extends Message> void publish(E event) {
        // Intentionally no-op.
      }

      @Override
      public <E extends Message> void subscribe(Class<E> eventClass, Consumer<E> handler) {
        // Intentionally no-op.
      }
    };
  }
}
