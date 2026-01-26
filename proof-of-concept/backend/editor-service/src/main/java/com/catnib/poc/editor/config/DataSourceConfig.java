package com.catnib.poc.editor.config;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.rls.RlsTenantDataSource;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Objects;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.flyway.autoconfigure.FlywayDataSource;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.util.StringUtils;

/**
 * Wraps DataSource with RLS tenant variable management for PostgreSQL (SaaS mode).
 *
 * <p><b>CRITICAL:</b> Wraps the auto-configured HikariDataSource to preserve pool settings and
 * connection-init-sql configuration.
 *
 * <p>Desktop mode (SQLite) does not support RLS and uses the standard auto-configured DataSource.
 */
@Configuration
@EnableConfigurationProperties(DataSourceProperties.class)
public class DataSourceConfig {

  /**
   * Internal HikariDataSource bean.
   *
   * <p>We manually configure this to avoid binding issues with @ConfigurationProperties and
   * DataSourceBuilder.
   */
  @Bean
  @Profile(ProfileNames.SAAS)
  public HikariDataSource internalHikariDataSource(DataSourceProperties properties) {
    HikariDataSource ds = new HikariDataSource();
    ds.setJdbcUrl(Objects.requireNonNull(properties.getUrl(), "DataSource URL cannot be null"));
    ds.setUsername(properties.getUsername());
    ds.setPassword(properties.getPassword());

    if (properties.getDriverClassName() != null) {
      ds.setDriverClassName(properties.getDriverClassName());
    }

    // Manually set connection init SQL to avoid ConfigurationProperties binding issues
    ds.setConnectionInitSql("SET search_path TO catnib_editor, public");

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
  @Profile(ProfileNames.SAAS)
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
  @Profile(ProfileNames.SAAS)
  public DataSource dataSource(
      @Qualifier("internalHikariDataSource") HikariDataSource internalHikariDataSource) {
    return new RlsTenantDataSource(internalHikariDataSource);
  }

  /*
   * Desktop mode: Use auto-configured DataSource (SQLite doesn't support RLS).
   *
   * No @Bean needed - Spring Boot auto-configuration handles SQLite DataSource.
   */
}
