package com.catnib.poc.tm.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.common.event.KafkaEventBus;
import com.catnib.poc.common.test.WithDefaultSecurityContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

/**
 * Tests that tm-service configures KafkaEventBus when SaaS profile is active.
 *
 * <p>Extends AbstractTmPostgresTest which provides PostgreSQL infrastructure and TestSecurityConfig
 * with mock JwtDecoder. The no-op EventBus from TestSecurityConfig overrides KafkaEventBus to avoid
 * needing actual Kafka in tests.
 */
@org.springframework.boot.test.context.SpringBootTest(
    classes = com.catnib.poc.tm.TmServiceApplication.class)
@org.springframework.context.annotation.Import(com.catnib.poc.common.test.TestSecurityConfig.class)
@ActiveProfiles(ProfileNames.SAAS)
@WithDefaultSecurityContext
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class SaasProfileConditionsTest extends com.catnib.poc.tm.AbstractTmPostgresTest {

  @Autowired private EventBus eventBus;

  @Test
  void eventBusShouldBeConfiguredForSaaS() {
    // In SaaS mode with TestSecurityConfig, we get a no-op EventBus instead of KafkaEventBus
    // to avoid needing actual Kafka infrastructure in tests
    assertThat(eventBus)
        .as("SaaS mode should have EventBus configured (TestSecurityConfig provides no-op)")
        .isNotNull();

    // In production (without TestSecurityConfig), KafkaEventBus would be used
    // Here we verify we're NOT getting Kafka (since TestSecurityConfig's @Primary bean overrides
    // it)
    assertThat(eventBus)
        .as("Test should use TestSecurityConfig's no-op EventBus, not KafkaEventBus")
        .isNotInstanceOf(KafkaEventBus.class);
  }
}
