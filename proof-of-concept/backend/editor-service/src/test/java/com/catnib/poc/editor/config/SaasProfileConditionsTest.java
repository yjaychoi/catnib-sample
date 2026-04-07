package com.catnib.poc.editor.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.editor.EditorServiceApplication;
import com.catnib.poc.editor.usecase.authz.CheckResourceAccess;
import com.catnib.poc.platform.event.EventBus;
import com.catnib.poc.platform.event.KafkaEventBus;
import com.catnib.poc.platform.ratelimit.DistributedRateLimiter;
import com.catnib.poc.platform.ratelimit.InMemoryDistributedRateLimiter;
import com.catnib.poc.platform.test.BaseSpringBootTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Verifies that editor-service keeps the real SaaS {@link KafkaEventBus} wiring by default. */
@BaseSpringBootTest(
    classes = EditorServiceApplication.class,
    webEnvironment = WebEnvironment.NONE,
    properties = {
      "catnib.grpc.server-port=0",
      "catnib.datasource.enabled=false",
      "catnib.jpa.enabled=false",
      "catnib.storage.enabled=false",
      "catnib.ratelimit.redis.enabled=false",
      "spring.main.lazy-initialization=true",
      "spring.autoconfigure.exclude="
          + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
          + "org.springframework.boot.orm.jpa.autoconfigure.HibernateJpaAutoConfiguration,"
          + "org.springframework.boot.data.jpa.autoconfigure.JpaRepositoriesAutoConfiguration,"
          + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration"
    })
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class SaasProfileConditionsTest {

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private CheckResourceAccess checkResourceAccess;

  @Autowired private EventBus eventBus;
  @Autowired private DistributedRateLimiter distributedRateLimiter;

  @Test
  void saasProfileUsesKafkaEventBus() {
    assertThat(eventBus).isInstanceOf(KafkaEventBus.class);
  }

  @Test
  void noRedisSaasTestContextUsesExplicitInMemoryLimiterFallback() {
    assertThat(distributedRateLimiter).isInstanceOf(InMemoryDistributedRateLimiter.class);
  }
}
