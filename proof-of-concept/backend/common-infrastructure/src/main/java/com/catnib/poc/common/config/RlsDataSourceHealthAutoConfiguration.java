package com.catnib.poc.common.config;

import com.catnib.poc.common.security.PrincipalContext;
import java.sql.SQLException;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.SimpleAutowireCandidateResolver;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.autoconfigure.contributor.ConditionalOnEnabledHealthIndicator;
import org.springframework.boot.health.contributor.CompositeHealthContributor;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthContributor;
import org.springframework.boot.health.contributor.HealthContributors;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.jdbc.autoconfigure.health.DataSourceHealthContributorAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.health.DataSourceHealthIndicatorProperties;
import org.springframework.boot.jdbc.health.DataSourceHealthIndicator;
import org.springframework.boot.jdbc.metadata.CompositeDataSourcePoolMetadataProvider;
import org.springframework.boot.jdbc.metadata.DataSourcePoolMetadata;
import org.springframework.boot.jdbc.metadata.DataSourcePoolMetadataProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import org.springframework.util.Assert;

/**
 * Tenant-aware DataSource health contributor that runs checks under SYSTEM context.
 *
 * <p>RLS-protected datasources require a TenantContext to obtain a connection. The default
 * DataSourceHealthIndicator does not set any context, so it fails after the RLS hardening. This
 * auto-configuration mirrors Spring Boot's DataSourceHealthContributorAutoConfiguration but wraps
 * each indicator to execute within {@link PrincipalContext#withSystemContext}.
 */
@AutoConfiguration(before = DataSourceHealthContributorAutoConfiguration.class)
@ConditionalOnClass({
  JdbcTemplate.class,
  AbstractRoutingDataSource.class,
  ConditionalOnEnabledHealthIndicator.class
})
@ConditionalOnBean(DataSource.class)
@ConditionalOnEnabledHealthIndicator("db")
@EnableConfigurationProperties(DataSourceHealthIndicatorProperties.class)
public class RlsDataSourceHealthAutoConfiguration implements InitializingBean {

  private final Collection<DataSourcePoolMetadataProvider> metadataProviders;

  @SuppressWarnings("NullAway.Init")
  private DataSourcePoolMetadataProvider poolMetadataProvider;

  public RlsDataSourceHealthAutoConfiguration(
      ObjectProvider<DataSourcePoolMetadataProvider> metadataProviders) {
    this.metadataProviders = metadataProviders.orderedStream().toList();
  }

  @Override
  public void afterPropertiesSet() {
    this.poolMetadataProvider = new CompositeDataSourcePoolMetadataProvider(this.metadataProviders);
  }

  @Bean
  @ConditionalOnMissingBean(name = {"dbHealthIndicator", "dbHealthContributor"})
  HealthContributor dbHealthContributor(
      ConfigurableListableBeanFactory beanFactory,
      DataSourceHealthIndicatorProperties dataSourceHealthIndicatorProperties,
      PrincipalContext principalContext) {
    Map<String, DataSource> dataSources =
        SimpleAutowireCandidateResolver.resolveAutowireCandidates(
            beanFactory, DataSource.class, false, true);
    if (dataSourceHealthIndicatorProperties.isIgnoreRoutingDataSources()) {
      Map<String, DataSource> filteredDatasources =
          dataSources.entrySet().stream()
              .filter((entry) -> !isRoutingDataSource(entry.getValue()))
              .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
      return createContributor(filteredDatasources, principalContext);
    }
    return createContributor(dataSources, principalContext);
  }

  private HealthContributor createContributor(
      Map<String, DataSource> beans, PrincipalContext principalContext) {
    Assert.notEmpty(beans, "'beans' must not be empty");
    if (beans.size() == 1) {
      return createContributor(beans.values().iterator().next(), principalContext);
    }
    return CompositeHealthContributor.fromMap(
        beans, (dataSource) -> createContributor(dataSource, principalContext));
  }

  private HealthContributor createContributor(
      DataSource source, PrincipalContext principalContext) {
    if (isRoutingDataSource(source)) {
      return new RoutingDataSourceHealthContributor(
          extractRoutingDataSource(source),
          (dataSource) -> createContributor(dataSource, principalContext));
    }
    DataSourceHealthIndicator delegate =
        new DataSourceHealthIndicator(source, getValidationQuery(source));
    return new PrincipalContextHealthIndicator(delegate, principalContext);
  }

  private @Nullable String getValidationQuery(DataSource source) {
    DataSourcePoolMetadata poolMetadata =
        this.poolMetadataProvider.getDataSourcePoolMetadata(source);
    return (poolMetadata != null) ? poolMetadata.getValidationQuery() : null;
  }

  private static boolean isRoutingDataSource(DataSource dataSource) {
    if (dataSource instanceof AbstractRoutingDataSource) {
      return true;
    }
    try {
      return dataSource.isWrapperFor(AbstractRoutingDataSource.class);
    } catch (SQLException ex) {
      return false;
    }
  }

  private static AbstractRoutingDataSource extractRoutingDataSource(DataSource dataSource) {
    if (dataSource instanceof AbstractRoutingDataSource routingDataSource) {
      return routingDataSource;
    }
    try {
      return dataSource.unwrap(AbstractRoutingDataSource.class);
    } catch (SQLException ex) {
      throw new IllegalStateException(
          "Failed to unwrap AbstractRoutingDataSource from " + dataSource, ex);
    }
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

  /**
   * {@link CompositeHealthContributor} used for {@link AbstractRoutingDataSource} beans where the
   * overall health is composed of a {@link DataSourceHealthIndicator} for each routed datasource.
   */
  static class RoutingDataSourceHealthContributor implements CompositeHealthContributor {

    private static final String UNNAMED_DATASOURCE_KEY = "unnamed";

    private final CompositeHealthContributor delegate;

    RoutingDataSourceHealthContributor(
        AbstractRoutingDataSource routingDataSource,
        Function<DataSource, HealthContributor> contributorFunction) {
      Map<String, DataSource> routedDataSources =
          routingDataSource.getResolvedDataSources().entrySet().stream()
              .collect(
                  Collectors.toMap(
                      (entry) -> Objects.toString(entry.getKey(), UNNAMED_DATASOURCE_KEY),
                      Map.Entry::getValue));
      this.delegate = CompositeHealthContributor.fromMap(routedDataSources, contributorFunction);
    }

    @Override
    public @Nullable HealthContributor getContributor(String name) {
      return this.delegate.getContributor(name);
    }

    @Override
    public Stream<HealthContributors.Entry> stream() {
      return this.delegate.stream();
    }
  }
}
