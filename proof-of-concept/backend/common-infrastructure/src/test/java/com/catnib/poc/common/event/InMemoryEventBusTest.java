package com.catnib.poc.common.event;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.event.DomainEvent;
import com.catnib.poc.common.event.InMemoryEventBus;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class InMemoryEventBusTest {

    @Test
    void publishAndReceive() throws Exception {
        InMemoryEventBus bus = new InMemoryEventBus();
        AtomicReference<DomainEvent> received = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);

        bus.subscribe("topic", event -> {
            received.set(event);
            latch.countDown();
        });

        DomainEvent event = DomainEvent.of("TestEvent", "123", Map.of("message", "hello-memory"));
        bus.publish("topic", event);

        assertThat(latch.await(1, TimeUnit.SECONDS)).isTrue();
        assertThat(received.get()).isNotNull();
        assertThat(received.get().eventType()).isEqualTo("TestEvent");
        assertThat(received.get().payload().get("message")).isEqualTo("hello-memory");
    }
}
