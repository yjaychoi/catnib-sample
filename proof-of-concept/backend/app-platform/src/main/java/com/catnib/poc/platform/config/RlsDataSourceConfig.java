package com.catnib.poc.platform.config;

import com.catnib.poc.platform.ProfileNames;
import com.catnib.poc.platform.rls.RlsTenantDataSource;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Objects;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.flyway.autoconfigure.FlywayDataSource;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.util.StringUtils;

/**
 * Shared DataSource configuration for RLS support (SaaS mode).
 *
 * <p>Consolidates DataSource logic previously duplicated in editor-service and tm-service.
 */
@Configuration
@Profile(ProfileNames.SAAS)
@ConditionalOnProperty(
    name = "catnib.datasource.enabled",
    havingValue = "true",
    matchIfMissing = true)
@EnableConfigurationProperties(DataSourceProperties.class)
public class RlsDataSourceConfig {

  /**
   * Internal HikariDataSource bean.
   *
   * <p>We use @ConfigurationProperties to bind spring.datasource.hikari properties (including
   * connection-init-sql) to the DataSource instance created by the builder.
   *
   * <p>CRITICAL: Explicitly set connectionInitSql from properties if available to ensure proper
   * schema search path configuration (e.g. SET search_path TO catnib_tm, public).
   */
  @Bean
  @ConfigurationProperties("spring.datasource.hikari")
  public HikariDataSource internalHikariDataSource(
      DataSourceProperties properties,
      @Value("${spring.datasource.hikari.connection-init-sql:}") String connectionInitSql) {
    HikariDataSource ds =
        properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();

    if (StringUtils.hasText(connectionInitSql)) {
      ds.setConnectionInitSql(connectionInitSql);
    }

    return ds;
  }

  /**
   * Dedicated DataSource for Flyway migrations.
   *
   * <p><b>CRITICAL:</b> This bypasses {@link RlsTenantDataSource} because migrations run without a
   * tenant context (and need to create global roles/schemas).
   */
  @Bean
  @FlywayDataSource
  public DataSource flywayDataSource(
      DataSourceProperties mainProperties,
      @Value("${spring.flyway.user}") String flywayUser,
      @Value("${spring.flyway.password}") String flywayPassword,
      @Value("${spring.flyway.url:}") String flywayUrl) {

    String url = StringUtils.hasText(flywayUrl) ? flywayUrl : mainProperties.getUrl();

    HikariDataSource ds = new HikariDataSource();
    ds.setJdbcUrl(Objects.requireNonNull(url, "Flyway URL cannot be null"));
    ds.setUsername(flywayUser);
    ds.setPassword(flywayPassword);
    ds.setMaximumPoolSize(2);
    ds.setMinimumIdle(0);

    if (mainProperties.getDriverClassName() != null) {
      ds.setDriverClassName(mainProperties.getDriverClassName());
    }

    return ds;
  }

  /**
   * PostgreSQL DataSource with RLS tenant variable support.
   *
   * <p>Wraps the configured HikariCP pool to set {@code app.tenant_id} session variable on
   * connection checkout and reset on return.
   *
   * @param internalHikariDataSource the configured HikariDataSource
   * @return wrapped DataSource with RLS support
   */
  @Bean
  @Primary
  public DataSource dataSource(
      @Qualifier("internalHikariDataSource") HikariDataSource internalHikariDataSource,
      com.catnib.poc.platform.rls.RlsTenantContextGuard guard) {
    return new RlsTenantDataSource(internalHikariDataSource, guard);
  }
}
