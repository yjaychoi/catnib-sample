package com.catnib.poc.editor.event;

import java.util.function.Consumer;

public interface EventBus {
    void publish(String topic, String payload);

    void subscribe(String topic, Consumer<String> handler);
}
