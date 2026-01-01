package com.catnib.poc.desktop.config;

import com.catnib.poc.common.jpa.TenantIdentifierResolver;
import jakarta.persistence.EntityManager;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;
import org.hibernate.cfg.AvailableSettings;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.util.StringUtils;

/**
 * Dual persistence configuration for desktop bundle.
 *
 * <p>Creates separate {@link javax.sql.DataSource}, {@link
 * org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean}, and {@link
 * org.springframework.transaction.PlatformTransactionManager} for each service:
 *
 * <ul>
 *   <li>Editor service → {@code ~/.catnib-poc/editor.db}
 *   <li>TM service → {@code ~/.catnib-poc/tm.db}
 * </ul>
 *
 * <p>This enables running both services in one JVM while maintaining database isolation, matching
 * the SaaS schema-per-service approach.
 */
@Configuration
class DesktopPersistenceConfig {

  @Bean
  @ConfigurationProperties("catnib.datasource.contexts.editor-service")
  DataSourceProperties editorDataSourceProperties() {
    return new DataSourceProperties();
  }

  @Bean
  DataSource editorDataSource(
      @Qualifier("editorDataSourceProperties") DataSourceProperties properties) {
    return properties.initializeDataSourceBuilder().build();
  }

  @Bean
  @ConfigurationProperties("catnib.datasource.contexts.tm-service")
  DataSourceProperties tmDataSourceProperties() {
    return new DataSourceProperties();
  }

  @Bean
  DataSource tmDataSource(
      @Qualifier("tmDataSourceProperties") DataSourceProperties properties,
      SqleanRegexLoader regexLoader) {
    com.zaxxer.hikari.HikariDataSource dataSource =
        properties
            .initializeDataSourceBuilder()
            .type(com.zaxxer.hikari.HikariDataSource.class)
            .build();

    // Enable extensions in SQLite driver
    dataSource.addDataSourceProperty("enable_load_extension", "true");

    // Load regex extension on connection init
    String path = regexLoader.getExtensionPath();
    if (path != null) {
      // Ensure path uses forward slashes to avoid escaping issues in SQL string
      String safePath = path.replace('\\', '/');
      dataSource.setConnectionInitSql(
          "SELECT load_extension('" + safePath + "', 'sqlite3_regexp_init')");
    }

    return FtsFilteringDataSource.wrap(dataSource);
  }

  @Configuration
  @EnableJpaRepositories(
      basePackages = "com.catnib.poc.editor",
      entityManagerFactoryRef = "editorEntityManagerFactory",
      transactionManagerRef = "editorTransactionManager")
  static class EditorJpaConfig {

    @Bean
    LocalContainerEntityManagerFactoryBean editorEntityManagerFactory(
        @Qualifier("editorDataSource") DataSource dataSource,
        Environment environment,
        TenantIdentifierResolver tenantResolver) {
      return buildEmf(
          "editor", dataSource, environment, List.of("com.catnib.poc.editor"), tenantResolver);
    }

    @Bean
    EntityManager editorEntityManager(
        @Qualifier("editorEntityManagerFactory") LocalContainerEntityManagerFactoryBean emf) {
      return SharedEntityManagerCreator.createSharedEntityManager(
          Objects.requireNonNull(emf.getObject()));
    }

    @Bean
    JpaTransactionManager editorTransactionManager(
        @Qualifier("editorEntityManagerFactory") LocalContainerEntityManagerFactoryBean emf) {
      return new JpaTransactionManager(Objects.requireNonNull(emf.getObject()));
    }
  }

  @Configuration
  @EnableJpaRepositories(
      basePackages = "com.catnib.poc.tm",
      entityManagerFactoryRef = "tmEntityManagerFactory",
      transactionManagerRef = "tmTransactionManager")
  static class TmJpaConfig {

    @Bean
    LocalContainerEntityManagerFactoryBean tmEntityManagerFactory(
        @Qualifier("tmDataSource") DataSource dataSource,
        Environment environment,
        TenantIdentifierResolver tenantResolver) {
      return buildEmf("tm", dataSource, environment, List.of("com.catnib.poc.tm"), tenantResolver);
    }

    @Bean
    EntityManager tmEntityManager(
        @Qualifier("tmEntityManagerFactory") LocalContainerEntityManagerFactoryBean emf) {
      return SharedEntityManagerCreator.createSharedEntityManager(
          Objects.requireNonNull(emf.getObject()));
    }

    @Bean
    JpaTransactionManager tmTransactionManager(
        @Qualifier("tmEntityManagerFactory") LocalContainerEntityManagerFactoryBean emf) {
      return new JpaTransactionManager(Objects.requireNonNull(emf.getObject()));
    }
  }

  private static LocalContainerEntityManagerFactoryBean buildEmf(
      String unitName,
      DataSource dataSource,
      Environment environment,
      List<String> packages,
      TenantIdentifierResolver tenantResolver) {
    HibernateJpaVendorAdapter vendorAdapter = new HibernateJpaVendorAdapter();
    LocalContainerEntityManagerFactoryBean factoryBean =
        new LocalContainerEntityManagerFactoryBean();
    factoryBean.setDataSource(dataSource);
    factoryBean.setJpaVendorAdapter(vendorAdapter);
    factoryBean.setPackagesToScan(packages.toArray(new String[0]));
    factoryBean.setPersistenceUnitName(unitName);
    factoryBean.setJpaPropertyMap(determineJpaProperties(environment, tenantResolver));
    return factoryBean;
  }

  private static Map<String, Object> determineJpaProperties(
      Environment environment, TenantIdentifierResolver tenantResolver) {
    Map<String, Object> props = new HashMap<>();
    String dialect = environment.getProperty("spring.jpa.database-platform");
    if (StringUtils.hasText(dialect)) {
      props.put("hibernate.dialect", dialect);
    }
    String ddlAuto = environment.getProperty("spring.jpa.hibernate.ddl-auto");
    if (StringUtils.hasText(ddlAuto)) {
      props.put("hibernate.hbm2ddl.auto", ddlAuto);
    }
    // Register multi-tenancy resolver for @TenantId support
    props.put(AvailableSettings.MULTI_TENANT_IDENTIFIER_RESOLVER, tenantResolver);
    return props;
  }
}
