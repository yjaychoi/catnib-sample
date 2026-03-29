package com.catnib.poc.desktop.config;

import com.catnib.poc.platform.desktop.DesktopModuleDescriptorLoader;
import com.catnib.poc.platform.desktop.DesktopPersistenceSliceDescriptor;
import com.catnib.poc.platform.desktop.DesktopRuntimeProperties;
import com.catnib.poc.platform.jpa.SecurityTenantResolver;
import com.zaxxer.hikari.HikariDataSource;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.cfg.SchemaToolingSettings;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanClassLoaderAware;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;
import org.springframework.core.Ordered;
import org.springframework.core.PriorityOrdered;
import org.springframework.core.env.Environment;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.util.StringUtils;
import org.sqlite.SQLiteDataSource;

/**
 * Registers desktop persistence beans for every declared desktop persistence slice.
 *
 * <p>The desktop bundle remains a modular monolith with explicit service-owned slices. Bean names
 * stay stable (`editor*`, `tm*`, etc.), but the central desktop runtime no longer hard-codes which
 * slices exist.
 */
@Configuration(proxyBeanMethods = false)
@Role(BeanDefinition.ROLE_INFRASTRUCTURE)
class DesktopPersistenceConfig
    implements BeanDefinitionRegistryPostProcessor,
        BeanFactoryAware,
        BeanClassLoaderAware,
        EnvironmentAware,
        PriorityOrdered {

  private @Nullable ConfigurableListableBeanFactory beanFactory;
  private @Nullable ClassLoader beanClassLoader;
  private @Nullable Environment environment;

  @Override
  public void setBeanFactory(org.springframework.beans.factory.BeanFactory beanFactory)
      throws BeansException {
    this.beanFactory = (ConfigurableListableBeanFactory) beanFactory;
  }

  @Override
  public void setBeanClassLoader(ClassLoader classLoader) {
    this.beanClassLoader = classLoader;
  }

  @Override
  public void setEnvironment(Environment environment) {
    this.environment = environment;
  }

  @Override
  public void postProcessBeanDefinitionRegistry(BeanDefinitionRegistry registry)
      throws BeansException {
    for (DesktopPersistenceSliceDescriptor slice : persistenceSlices()) {
      registerDataSourceProperties(registry, slice);
      registerDataSource(registry, slice);
      registerEntityManagerFactory(registry, slice);
      registerEntityManager(registry, slice);
      registerTransactionManager(registry, slice);
    }
  }

  @Override
  public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory)
      throws BeansException {
    // no-op
  }

  @Override
  public int getOrder() {
    return Ordered.HIGHEST_PRECEDENCE;
  }

  private List<DesktopPersistenceSliceDescriptor> persistenceSlices() {
    ClassLoader classLoader =
        beanClassLoader != null ? beanClassLoader : Thread.currentThread().getContextClassLoader();
    return DesktopModuleDescriptorLoader.load(classLoader).stream()
        .flatMap(descriptor -> descriptor.persistenceSlices().stream())
        .toList();
  }

  private void registerDataSourceProperties(
      BeanDefinitionRegistry registry, DesktopPersistenceSliceDescriptor slice) {
    registry.registerBeanDefinition(
        slice.dataSourcePropertiesBeanName(),
        BeanDefinitionBuilder.genericBeanDefinition(
                DataSourceProperties.class, () -> resolveDataSourceProperties(slice))
            .getBeanDefinition());
  }

  private void registerDataSource(
      BeanDefinitionRegistry registry, DesktopPersistenceSliceDescriptor slice) {
    registry.registerBeanDefinition(
        slice.dataSourceBeanName(),
        BeanDefinitionBuilder.genericBeanDefinition(DataSource.class, () -> buildDataSource(slice))
            .getBeanDefinition());
  }

  private void registerEntityManagerFactory(
      BeanDefinitionRegistry registry, DesktopPersistenceSliceDescriptor slice) {
    registry.registerBeanDefinition(
        slice.entityManagerFactoryBeanName(),
        BeanDefinitionBuilder.genericBeanDefinition(
                LocalContainerEntityManagerFactoryBean.class,
                () -> buildEntityManagerFactory(slice))
            .getBeanDefinition());
  }

  private void registerEntityManager(
      BeanDefinitionRegistry registry, DesktopPersistenceSliceDescriptor slice) {
    var definition =
        BeanDefinitionBuilder.rootBeanDefinition(SharedEntityManagerCreator.class)
            .setFactoryMethod("createSharedEntityManager")
            .addConstructorArgReference(slice.entityManagerFactoryBeanName())
            .getBeanDefinition();
    registry.registerBeanDefinition(slice.entityManagerBeanName(), definition);
  }

  private void registerTransactionManager(
      BeanDefinitionRegistry registry, DesktopPersistenceSliceDescriptor slice) {
    registry.registerBeanDefinition(
        slice.transactionManagerBeanName(),
        BeanDefinitionBuilder.rootBeanDefinition(JpaTransactionManager.class)
            .addConstructorArgReference(slice.entityManagerFactoryBeanName())
            .getBeanDefinition());
  }

  private DataSourceProperties resolveDataSourceProperties(
      DesktopPersistenceSliceDescriptor slice) {
    Binder binder = Binder.get(environment());
    DataSourceProperties properties =
        binder
            .bind(
                "catnib.datasource.contexts." + slice.contextId(),
                Bindable.of(DataSourceProperties.class))
            .orElseGet(DataSourceProperties::new);
    if (!StringUtils.hasText(properties.getUrl())) {
      properties.setUrl(defaultSqliteUrl(slice.defaultSqliteDbFile()));
    }
    if (!StringUtils.hasText(properties.getDriverClassName())) {
      properties.setDriverClassName("org.sqlite.JDBC");
    }
    return properties;
  }

  private String defaultSqliteUrl(String defaultSqliteDbFile) {
    return "jdbc:sqlite:"
        + DesktopRuntimeProperties.bind(environment()).sqliteDbPath(defaultSqliteDbFile);
  }

  private DataSource buildDataSource(DesktopPersistenceSliceDescriptor slice) {
    DataSourceProperties properties = resolveDataSourceProperties(slice);
    return slice.loadSqleanRegex()
        ? buildRegexEnabledSqliteDataSource(properties)
        : properties.initializeDataSourceBuilder().build();
  }

  private DataSource buildRegexEnabledSqliteDataSource(DataSourceProperties properties) {
    SQLiteDataSource sqliteDataSource =
        properties.initializeDataSourceBuilder().type(SQLiteDataSource.class).build();
    sqliteDataSource.setLoadExtension(true);

    String extensionPath = beanFactory().getBean(SqleanRegexLoader.class).getExtensionPath();
    HikariDataSource hikariDataSource = new HikariDataSource();
    hikariDataSource.setDataSource(
        new ConnectionInitializingDataSource(sqliteDataSource, sqleanInitializer(extensionPath)));
    return hikariDataSource;
  }

  static ConnectionInitializingDataSource.ConnectionInitializer sqleanInitializer(
      String extensionPath) {
    return connection -> {
      try (var statement = connection.prepareStatement("select load_extension(?, ?)")) {
        statement.setString(1, extensionPath);
        statement.setString(2, "sqlite3_regexp_init");
        statement.execute();
      }
    };
  }

  private LocalContainerEntityManagerFactoryBean buildEntityManagerFactory(
      DesktopPersistenceSliceDescriptor slice) {
    SecurityTenantResolver tenantResolver = beanFactory().getBean(SecurityTenantResolver.class);
    LocalContainerEntityManagerFactoryBean factoryBean =
        new LocalContainerEntityManagerFactoryBean();
    factoryBean.setDataSource(beanFactory().getBean(slice.dataSourceBeanName(), DataSource.class));
    factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
    factoryBean.setPackagesToScan(slice.entityBasePackages().toArray(String[]::new));
    factoryBean.setPersistenceUnitName(slice.beanPrefix());
    factoryBean.setJpaPropertyMap(determineJpaProperties(slice, tenantResolver));
    return factoryBean;
  }

  private Map<String, Object> determineJpaProperties(
      DesktopPersistenceSliceDescriptor slice, SecurityTenantResolver tenantResolver) {
    Map<String, Object> props = new HashMap<>();
    String dialect = environment().getProperty("spring.jpa.database-platform");
    if (StringUtils.hasText(dialect)) {
      props.put("hibernate.dialect", dialect);
    }
    String ddlAuto = environment().getProperty("spring.jpa.hibernate.ddl-auto");
    if (StringUtils.hasText(ddlAuto)) {
      props.put("hibernate.hbm2ddl.auto", ddlAuto);
    }
    props.put(AvailableSettings.MULTI_TENANT_IDENTIFIER_RESOLVER, tenantResolver);
    if (slice.filterFtsVirtualTables()) {
      props.put(
          SchemaToolingSettings.SCHEMA_MANAGEMENT_TOOL, DesktopSqliteSchemaManagementTool.class);
    }
    return props;
  }

  private ConfigurableListableBeanFactory beanFactory() {
    if (beanFactory == null) {
      throw new IllegalStateException("BeanFactory has not been initialized");
    }
    return beanFactory;
  }

  private Environment environment() {
    if (environment == null) {
      throw new IllegalStateException("Environment has not been initialized");
    }
    return environment;
  }
}
