package com.catnib.poc.platform.desktop;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Declares one service-owned desktop persistence slice. */
@Target({})
@Retention(RetentionPolicy.RUNTIME)
public @interface DesktopPersistenceSlice {

  /** Stable bean prefix used for DataSource / EMF / EntityManager / transaction-manager beans. */
  String beanPrefix();

  /** Stable configuration context ID under {@code catnib.datasource.contexts.*}. */
  String contextId();

  /** Base packages containing repository beans that belong to this slice. */
  String[] repositoryBasePackages();

  /** Base packages containing JPA entities owned by this slice. */
  String[] entityBasePackages();

  /** Package prefixes that should route to this slice's transaction manager. */
  String[] transactionalPackagePrefixes();

  /** Default SQLite database filename under {@code catnib.desktop.data-dir}. */
  String defaultSqliteDbFile();

  /** Default Flyway migration locations for this slice. */
  String[] flywayLocations();

  /** Default Flyway history table for this slice. Empty means derive from {@code beanPrefix}. */
  String flywayHistoryTable() default "";

  /** Whether the SQLite datasource should load the SQLean regex extension on connect. */
  boolean loadSqleanRegex() default false;

  /** Whether the datasource should filter SQLite FTS virtual tables from Hibernate metadata. */
  boolean filterFtsVirtualTables() default false;
}
