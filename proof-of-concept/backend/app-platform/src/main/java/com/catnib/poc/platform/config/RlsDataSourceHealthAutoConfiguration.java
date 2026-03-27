package com.catnib.poc.platform.config;

import com.catnib.poc.platform.security.PrincipalContext;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.health.autoconfigure.contributor.ConditionalOnEnabledHealthIndicator;
import org.springframework.boot.health.contributor.CompositeHealthContributor;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthContributor;
import org.springframework.boot.health.contributor.HealthContributors;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.jdbc.autoconfigure.health.DataSourceHealthContributorAutoConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Wraps Boot-managed {@code db} health contributors so checks run under SYSTEM context.
 *
 * <p>RLS-protected datasources require a tenant context to obtain a connection. Boot already owns
 * datasource candidate discovery and contributor assembly, so this configuration only decorates the
 * container-managed {@code dbHealthIndicator} / {@code dbHealthContributor} beans instead of
 * recreating them.
 */
@AutoConfiguration(after = DataSourceHealthContributorAutoConfiguration.class)
@ConditionalOnClass({
  HealthIndicator.class,
  CompositeHealthContributor.class,
  ConditionalOnEnabledHealthIndicator.class
})
@ConditionalOnBean(PrincipalContext.class)
@ConditionalOnEnabledHealthIndicator("db")
public class RlsDataSourceHealthAutoConfiguration {

  @Bean
  static BeanPostProcessor dbHealthContributorWrappingPostProcessor(
      PrincipalContext principalContext) {
    return new BeanPostProcessor() {
      @Override
      public Object postProcessAfterInitialization(Object bean, String beanName)
          throws BeansException {
        if (!"dbHealthIndicator".equals(beanName) && !"dbHealthContributor".equals(beanName)) {
          return bean;
        }
        return wrapContributor(bean, principalContext);
      }
    };
  }

  private static Object wrapContributor(Object bean, PrincipalContext principalContext) {
    if (bean instanceof PrincipalContextHealthIndicator
        || bean instanceof PrincipalContextCompositeHealthContributor) {
      return bean;
    }
    if (bean instanceof CompositeHealthContributor compositeHealthContributor) {
      return new PrincipalContextCompositeHealthContributor(
          compositeHealthContributor, principalContext);
    }
    if (bean instanceof HealthIndicator healthIndicator) {
      return new PrincipalContextHealthIndicator(healthIndicator, principalContext);
    }
    return bean;
  }

  private static final class PrincipalContextHealthIndicator implements HealthIndicator {
    private final HealthIndicator delegate;
    private final PrincipalContext principalContext;

    private PrincipalContextHealthIndicator(
        HealthIndicator delegate, PrincipalContext principalContext) {
      this.delegate = delegate;
      this.principalContext = principalContext;
    }

    @Override
    public Health health() {
      return principalContext.withSystemContext(() -> delegate.health());
    }
  }

  private static final class PrincipalContextCompositeHealthContributor
      implements CompositeHealthContributor {

    private final CompositeHealthContributor delegate;
    private final PrincipalContext principalContext;

    private PrincipalContextCompositeHealthContributor(
        CompositeHealthContributor delegate, PrincipalContext principalContext) {
      this.delegate = delegate;
      this.principalContext = principalContext;
    }

    @Override
    public @Nullable HealthContributor getContributor(String name) {
      HealthContributor contributor = delegate.getContributor(name);
      return contributor != null
          ? (HealthContributor) wrapContributor(contributor, principalContext)
          : null;
    }

    @Override
    public Stream<HealthContributors.Entry> stream() {
      return delegate.stream()
          .map(
              entry ->
                  new HealthContributors.Entry(
                      entry.name(),
                      (HealthContributor) wrapContributor(entry.contributor(), principalContext)));
    }
  }
}
