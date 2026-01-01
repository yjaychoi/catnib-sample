package com.catnib.poc.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.common.event.KafkaEventBus;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Tests profile-based conditional bean registration.
 *
 * <p>Desktop test verifies EventBus is discovered and is not KafkaEventBus (InMemoryEventBus is in
 * desktop-bundle and not available in this test's classpath, but would be at runtime).
 */
class ProfileConditionsTest {

  @Configuration
  @Import(CommonInfrastructureAutoConfiguration.class)
  static class TestConfig {
    @Bean
    KafkaTemplate<String, String> kafkaTemplate() {
      return mock(KafkaTemplate.class);
    }

    @Bean
    ConsumerFactory<String, String> consumerFactory() {
      return mock(ConsumerFactory.class);
    }
  }

  @Nested
  @SpringBootTest(classes = TestConfig.class)
  @ActiveProfiles(ProfileNames.DESKTOP)
  static class DesktopProfileTest {

    @Autowired(required = false)
    private EventBus eventBus;

    @Test
    void eventBusShouldNotBeKafkaIfPresent() {
      // InMemoryEventBus is in desktop-bundle (not available in common-infrastructure tests)
      // At runtime, it would be discovered via component scanning
      // This test verifies: if EventBus exists, it's not Kafka (desktop condition blocks Kafka)
      if (eventBus != null) {
        assertThat(eventBus).isNotInstanceOf(KafkaEventBus.class);
      }
      // If null, that's expected - InMemoryEventBus isn't in the test classpath
    }
  }

  @Nested
  @SpringBootTest(classes = TestConfig.class)
  @ActiveProfiles(ProfileNames.SAAS)
  static class SaasProfileTest {

    @Autowired private EventBus eventBus;

    @Test
    void eventBusShouldBeKafka() {
      assertThat(eventBus).isInstanceOf(KafkaEventBus.class);
    }
  }
}
