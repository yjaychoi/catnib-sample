package com.catnib.poc.documentio.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.documentio.DocumentIoServiceApplication;
import com.catnib.poc.platform.event.EventBus;
import com.catnib.poc.platform.event.KafkaEventBus;
import com.catnib.poc.platform.test.BaseSpringBootTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.annotation.DirtiesContext;

/**
 * Verifies that document-io-service keeps the real SaaS {@link KafkaEventBus} wiring by default.
 */
@BaseSpringBootTest(
    classes = DocumentIoServiceApplication.class,
    webEnvironment = WebEnvironment.NONE,
    properties = {
      "catnib.grpc.server-port=0",
      "catnib.jpa.enabled=false",
      "catnib.storage.enabled=false",
      "spring.main.lazy-initialization=true"
    })
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class SaasProfileConditionsTest {

  @Autowired private EventBus eventBus;

  @Test
  void saasProfileUsesKafkaEventBus() {
    assertThat(eventBus).isInstanceOf(KafkaEventBus.class);
  }
}
