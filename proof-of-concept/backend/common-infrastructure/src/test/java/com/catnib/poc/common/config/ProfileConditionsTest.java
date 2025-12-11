package com.catnib.poc.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.common.event.InMemoryEventBus;
import com.catnib.poc.common.event.KafkaEventBus;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;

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
    class DesktopProfileTest {

        @Autowired
        private EventBus eventBus;

        @Test
        void eventBusShouldBeInMemory() {
            assertThat(eventBus).isInstanceOf(InMemoryEventBus.class);
        }
    }

    @Nested
    @SpringBootTest(classes = TestConfig.class)
    @ActiveProfiles(ProfileNames.SAAS)
    class SaasProfileTest {

        @Autowired
        private EventBus eventBus;

        @Test
        void eventBusShouldBeKafka() {
            assertThat(eventBus).isInstanceOf(KafkaEventBus.class);
        }
    }
}
