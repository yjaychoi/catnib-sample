package com.catnib.poc.common.event;

import java.util.function.Consumer;

public interface EventBus {
    void publish(String topic, String payload);

    void subscribe(String topic, Consumer<String> handler);
}
