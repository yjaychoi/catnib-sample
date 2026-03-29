package com.catnib.poc.platform.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.security.PrincipalContext;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.health.contributor.CompositeHealthContributor;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthContributor;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class RlsDataSourceHealthAutoConfigurationTest {

  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(RlsDataSourceHealthAutoConfiguration.class));

  @Test
  void wrapsDbHealthIndicatorBean() {
    contextRunner
        .withUserConfiguration(SingleIndicatorConfig.class)
        .run(
            context -> {
              RecordingPrincipalContext principalContext =
                  context.getBean(RecordingPrincipalContext.class);
              HealthIndicator indicator =
                  context.getBean("dbHealthIndicator", HealthIndicator.class);
              assertThat(principalContext.systemContextInvocations()).hasValue(0);
              Health health = Objects.requireNonNull(indicator.health());
              assertThat(health.getStatus().getCode()).isEqualTo("UP");
              assertThat(principalContext.systemContextInvocations()).hasValue(1);
            });
  }

  @Test
  void wrapsCompositeDbHealthContributorBean() {
    contextRunner
        .withUserConfiguration(CompositeContributorConfig.class)
        .run(
            context -> {
              RecordingPrincipalContext principalContext =
                  context.getBean(RecordingPrincipalContext.class);
              CompositeHealthContributor contributor =
                  context.getBean("dbHealthContributor", CompositeHealthContributor.class);
              HealthContributor primaryContributor =
                  Objects.requireNonNull(contributor.getContributor("primary"));
              assertThat(primaryContributor).isInstanceOf(HealthIndicator.class);
              assertThat(principalContext.systemContextInvocations()).hasValue(0);
              Health health =
                  Objects.requireNonNull(((HealthIndicator) primaryContributor).health());

              assertThat(health.getStatus().getCode()).isEqualTo("UP");
              assertThat(principalContext.systemContextInvocations()).hasValue(1);
            });
  }

  @Test
  void recursivelyWrapsNestedCompositeContributors() {
    contextRunner
        .withUserConfiguration(NestedCompositeContributorConfig.class)
        .run(
            context -> {
              RecordingPrincipalContext principalContext =
                  context.getBean(RecordingPrincipalContext.class);
              CompositeHealthContributor root =
                  context.getBean("dbHealthContributor", CompositeHealthContributor.class);
              HealthContributor nestedContributor =
                  Objects.requireNonNull(root.getContributor("nested"));
              assertThat(nestedContributor).isInstanceOf(CompositeHealthContributor.class);
              HealthContributor leafContributor =
                  Objects.requireNonNull(
                      ((CompositeHealthContributor) nestedContributor).getContributor("leaf"));
              assertThat(leafContributor).isInstanceOf(HealthIndicator.class);
              assertThat(principalContext.systemContextInvocations()).hasValue(0);
              Health health = Objects.requireNonNull(((HealthIndicator) leafContributor).health());

              assertThat(health.getStatus().getCode()).isEqualTo("UP");
              assertThat(principalContext.systemContextInvocations()).hasValue(1);
            });
  }

  @Configuration(proxyBeanMethods = false)
  static class SingleIndicatorConfig {

    @Bean
    RecordingPrincipalContext principalContext() {
      return new RecordingPrincipalContext();
    }

    @Bean(name = "dbHealthIndicator")
    HealthIndicator dbHealthIndicator(RecordingPrincipalContext principalContext) {
      return new RequiresSystemContextHealthIndicator(principalContext);
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class CompositeContributorConfig {

    @Bean
    RecordingPrincipalContext principalContext() {
      return new RecordingPrincipalContext();
    }

    @Bean(name = "dbHealthContributor")
    CompositeHealthContributor dbHealthContributor(RecordingPrincipalContext principalContext) {
      return CompositeHealthContributor.fromMap(
          Map.of("primary", new RequiresSystemContextHealthIndicator(principalContext)));
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class NestedCompositeContributorConfig {

    @Bean
    RecordingPrincipalContext principalContext() {
      return new RecordingPrincipalContext();
    }

    @Bean(name = "dbHealthContributor")
    CompositeHealthContributor dbHealthContributor(RecordingPrincipalContext principalContext) {
      CompositeHealthContributor nested =
          CompositeHealthContributor.fromMap(
              Map.of("leaf", new RequiresSystemContextHealthIndicator(principalContext)));
      return CompositeHealthContributor.fromMap(Map.of("nested", nested));
    }
  }

  static final class RequiresSystemContextHealthIndicator implements HealthIndicator {

    private final RecordingPrincipalContext principalContext;

    private RequiresSystemContextHealthIndicator(RecordingPrincipalContext principalContext) {
      this.principalContext = principalContext;
    }

    @Override
    public Health health() {
      return principalContext.isInSystemContext()
          ? Health.up().build()
          : Health.down().withDetail("reason", "system context missing").build();
    }
  }

  static final class RecordingPrincipalContext implements PrincipalContext {

    private final ThreadLocal<Boolean> inSystemContext = ThreadLocal.withInitial(() -> false);
    private final AtomicInteger systemContextInvocations = new AtomicInteger();

    AtomicInteger systemContextInvocations() {
      return systemContextInvocations;
    }

    boolean isInSystemContext() {
      return inSystemContext.get();
    }

    @Override
    public UUID tenantId() {
      throw unsupported();
    }

    @Override
    public UUID userId() {
      throw unsupported();
    }

    @Override
    public @Nullable UUID tenantIdOrNullIfUnauthenticated() {
      return null;
    }

    @Override
    public @Nullable UUID userIdOrNullIfUnauthenticated() {
      return null;
    }

    @Override
    public List<String> authorityNamesOrEmptyIfUnauthenticated() {
      return List.of();
    }

    @Override
    public void withPrincipal(UUID tenantId, UUID userId, Runnable action) {
      throw unsupported();
    }

    @Override
    public <T> T withPrincipal(UUID tenantId, UUID userId, Supplier<T> action) {
      throw unsupported();
    }

    @Override
    public void withPrincipal(
        UUID tenantId, UUID userId, Collection<String> authorities, Runnable action) {
      throw unsupported();
    }

    @Override
    public <T> T withPrincipal(
        UUID tenantId, UUID userId, Collection<String> authorities, Supplier<T> action) {
      throw unsupported();
    }

    @Override
    public void withSystemUserForTenant(UUID tenantId, Runnable action) {
      throw unsupported();
    }

    @Override
    public <T> T withSystemUserForTenant(UUID tenantId, Supplier<T> action) {
      throw unsupported();
    }

    @Override
    public void withSystemContext(Runnable action) {
      withSystemContext(
          () -> {
            action.run();
            return null;
          });
    }

    @Override
    public <T> T withSystemContext(Supplier<T> action) {
      systemContextInvocations.incrementAndGet();
      boolean previous = inSystemContext.get();
      inSystemContext.set(true);
      try {
        return action.get();
      } finally {
        inSystemContext.set(previous);
      }
    }

    private UnsupportedOperationException unsupported() {
      return new UnsupportedOperationException("Not needed for db health tests");
    }
  }
}
