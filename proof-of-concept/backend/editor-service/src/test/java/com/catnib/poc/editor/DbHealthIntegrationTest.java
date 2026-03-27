package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import java.util.Iterator;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.CompositeHealthContributor;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthContributor;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.ApplicationContext;

@BaseSpringBootNoKafkaTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class DbHealthIntegrationTest extends AbstractEditorPostgresTest {

  @Autowired private ApplicationContext applicationContext;

  @Test
  void healthEndpointReportsDbUpUnderRls() {
    Health health = resolveDbHealth();
    assertThat(health.getStatus().getCode()).isEqualTo("UP");
  }

  private Health resolveDbHealth() {
    if (applicationContext.containsBean("dbHealthIndicator")) {
      HealthIndicator indicator =
          applicationContext.getBean("dbHealthIndicator", HealthIndicator.class);
      return Objects.requireNonNull(indicator.health());
    }

    CompositeHealthContributor contributor =
        applicationContext.getBean("dbHealthContributor", CompositeHealthContributor.class);
    Iterator<org.springframework.boot.health.contributor.HealthContributors.Entry> iterator =
        contributor.stream().iterator();
    assertThat(iterator.hasNext()).isTrue();
    return extractHealth(iterator.next().contributor());
  }

  private Health extractHealth(HealthContributor contributor) {
    if (contributor instanceof HealthIndicator indicator) {
      return Objects.requireNonNull(indicator.health());
    }
    if (contributor instanceof CompositeHealthContributor compositeContributor) {
      Iterator<org.springframework.boot.health.contributor.HealthContributors.Entry> iterator =
          compositeContributor.stream().iterator();
      assertThat(iterator.hasNext()).isTrue();
      return extractHealth(iterator.next().contributor());
    }
    throw new IllegalStateException(
        "Unsupported db health contributor type: " + contributor.getClass().getName());
  }
}
