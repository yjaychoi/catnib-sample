package com.catnib.poc.editor.event;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.event.InMemoryEventBus;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class InMemoryEventBusTest {

    @Test
    void publishAndReceive() throws Exception {
        InMemoryEventBus bus = new InMemoryEventBus();
        AtomicReference<String> payload = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);

        bus.subscribe("topic", message -> {
            payload.set(message);
            latch.countDown();
        });

        bus.publish("topic", "hello-memory");

        assertThat(latch.await(1, TimeUnit.SECONDS)).isTrue();
        assertThat(payload.get()).isEqualTo("hello-memory");
    }
}
