package com.catnib.poc.desktop.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.flyway.autoconfigure.FlywayProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

/**
 * Runs Flyway migrations for multiple SQLite databases before the ApplicationContext is refreshed,
 * ensuring tables exist before any JPA validation.
 *
 * <p>This initializer reads from {@code catnib.flyway.contexts} and {@code
 * catnib.datasource.contexts} to run migrations for each configured service (e.g., editor-service,
 * tm-service).
 *
 * <p>Desktop-bundle specific: This class is only used in the desktop-bundle module.
 */
public class DesktopFlywayInitializer
    implements ApplicationContextInitializer<ConfigurableApplicationContext> {

  private static final String SQLITE_URL_PREFIX = "jdbc:sqlite:";

  @Override
  public void initialize(ConfigurableApplicationContext applicationContext) {
    ConfigurableEnvironment env = applicationContext.getEnvironment();

    Binder binder = Binder.get(env);

    Map<String, FlywayProperties> flywayContexts =
        binder
            .bind("catnib.flyway.contexts", Bindable.mapOf(String.class, FlywayProperties.class))
            .orElseGet(HashMap::new);
    Map<String, DataSourceProperties> datasourceContexts =
        binder
            .bind(
                "catnib.datasource.contexts",
                Bindable.mapOf(String.class, DataSourceProperties.class))
            .orElseGet(HashMap::new);

    if (flywayContexts.isEmpty() || datasourceContexts.isEmpty()) {
      return;
    }

    flywayContexts.forEach(
        (name, flywayProps) -> {
          DataSourceProperties dsProps = datasourceContexts.get(name);
          if (dsProps != null) {
            runFlywayForContext(flywayProps, dsProps);
          }
        });
  }

  private void runFlywayForContext(FlywayProperties flywayProps, DataSourceProperties dsProps) {
    ensureSqliteDirectoryExists(dsProps.getUrl());

    DataSource dataSource = dsProps.initializeDataSourceBuilder().build();

    var flywayConfig =
        Flyway.configure()
            .dataSource(dataSource)
            .locations(toLocations(flywayProps.getLocations()))
            .baselineOnMigrate(flywayProps.isBaselineOnMigrate());

    if (!CollectionUtils.isEmpty(flywayProps.getSchemas())) {
      flywayConfig.schemas(flywayProps.getSchemas().toArray(String[]::new));
    }
    if (StringUtils.hasText(flywayProps.getTable())) {
      flywayConfig.table(flywayProps.getTable());
    }
    if (!CollectionUtils.isEmpty(flywayProps.getIgnoreMigrationPatterns())) {
      flywayConfig.ignoreMigrationPatterns(
          flywayProps.getIgnoreMigrationPatterns().toArray(String[]::new));
    }

    flywayConfig.load().migrate();
  }

  void ensureSqliteDirectoryExists(@Nullable String url) {
    if (!StringUtils.hasText(url) || !url.startsWith(SQLITE_URL_PREFIX)) {
      return;
    }

    String sqlitePath = url.substring(SQLITE_URL_PREFIX.length()).trim();
    if (isSqliteInMemoryPath(sqlitePath)) {
      return;
    }

    Path dbPath;
    try {
      dbPath = Path.of(sqlitePath).toAbsolutePath().normalize();
    } catch (RuntimeException ex) {
      throw sqlitePreflightFailure("Invalid SQLite database path", url, null, ex);
    }

    Path parent = dbPath.getParent();
    if (parent == null) {
      throw sqlitePreflightFailure("Could not resolve SQLite parent directory", url, dbPath, null);
    }

    try {
      Files.createDirectories(parent);
    } catch (Exception ex) {
      throw sqlitePreflightFailure("Failed to create SQLite parent directory", url, parent, ex);
    }

    if (!Files.isDirectory(parent)) {
      throw sqlitePreflightFailure("SQLite parent path is not a directory", url, parent, null);
    }
    if (!Files.isWritable(parent)) {
      throw sqlitePreflightFailure("SQLite parent directory is not writable", url, parent, null);
    }
  }

  private static boolean isSqliteInMemoryPath(String sqlitePath) {
    if (!StringUtils.hasText(sqlitePath)) {
      return true;
    }
    String lower = sqlitePath.toLowerCase(Locale.ROOT);
    if (":memory:".equals(lower) || lower.startsWith("file::memory:")) {
      return true;
    }
    return lower.startsWith("file:") && lower.contains("mode=memory");
  }

  private static IllegalStateException sqlitePreflightFailure(
      String reason, String jdbcUrl, @Nullable Path parentPath, @Nullable Throwable cause) {
    String parent = parentPath == null ? "<unresolved>" : parentPath.toString();
    String message = reason + " (jdbcUrl=" + jdbcUrl + ", parent=" + parent + ")";
    return cause == null
        ? new IllegalStateException(message)
        : new IllegalStateException(message, cause);
  }

  private String[] toLocations(List<String> locations) {
    List<String> effective = CollectionUtils.isEmpty(locations) ? List.of() : locations;
    List<String> chosen =
        effective.isEmpty() ? List.of("classpath:/db/migration/sqlite") : effective;
    return chosen.toArray(String[]::new);
  }
}
