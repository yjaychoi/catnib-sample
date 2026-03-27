package com.catnib.poc.platform.desktop;

import java.util.List;

/** Runtime descriptor for one desktop persistence slice. */
public record DesktopPersistenceSliceDescriptor(
    String moduleId,
    String beanPrefix,
    String contextId,
    List<String> repositoryBasePackages,
    List<String> entityBasePackages,
    List<String> transactionalPackagePrefixes,
    String defaultSqliteDbFile,
    List<String> flywayLocations,
    String flywayHistoryTable,
    boolean loadSqleanRegex,
    boolean filterFtsVirtualTables) {

  public String dataSourcePropertiesBeanName() {
    return beanPrefix + "DataSourceProperties";
  }

  public String dataSourceBeanName() {
    return beanPrefix + "DataSource";
  }

  public String entityManagerFactoryBeanName() {
    return beanPrefix + "EntityManagerFactory";
  }

  public String entityManagerBeanName() {
    return beanPrefix + "EntityManager";
  }

  public String transactionManagerBeanName() {
    return beanPrefix + "TransactionManager";
  }
}
