package com.catnib.poc.desktop.config;

import com.catnib.poc.platform.desktop.DesktopModuleDescriptorLoader;
import com.catnib.poc.platform.desktop.DesktopPathSecurity;
import com.catnib.poc.platform.desktop.DesktopPersistenceSliceDescriptor;
import com.catnib.poc.platform.desktop.DesktopRuntimeProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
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
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

/**
 * Runs Flyway migrations for each declared desktop persistence slice before context refresh.
 *
 * <p>Descriptor metadata provides defaults; {@code catnib.datasource.contexts.*} and {@code
 * catnib.flyway.contexts.*} remain sparse override namespaces.
 */
public class DesktopFlywayInitializer
    implements ApplicationContextInitializer<ConfigurableApplicationContext> {

  private static final String SQLITE_URL_PREFIX = "jdbc:sqlite:";

  @Override
  public void initialize(ConfigurableApplicationContext applicationContext) {
    ConfigurableEnvironment env = applicationContext.getEnvironment();
    Binder binder = Binder.get(env);

    Map<String, FlywayProperties> flywayOverrides =
        binder
            .bind("catnib.flyway.contexts", Bindable.mapOf(String.class, FlywayProperties.class))
            .orElseGet(HashMap::new);
    Map<String, DataSourceProperties> datasourceOverrides =
        binder
            .bind(
                "catnib.datasource.contexts",
                Bindable.mapOf(String.class, DataSourceProperties.class))
            .orElseGet(HashMap::new);

    ClassLoader classLoader =
        applicationContext.getClassLoader() != null
            ? applicationContext.getClassLoader()
            : Thread.currentThread().getContextClassLoader();
    List<DesktopPersistenceSliceDescriptor> slices =
        DesktopModuleDescriptorLoader.load(classLoader).stream()
            .flatMap(descriptor -> descriptor.persistenceSlices().stream())
            .toList();

    validateKnownContexts(slices, datasourceOverrides.keySet(), "catnib.datasource.contexts");
    validateKnownContexts(slices, flywayOverrides.keySet(), "catnib.flyway.contexts");

    for (DesktopPersistenceSliceDescriptor slice : slices) {
      runFlywayForSlice(
          effectiveFlywaySettings(slice, flywayOverrides.get(slice.contextId()), env),
          effectiveDataSourceProperties(
              slice,
              datasourceOverrides.get(slice.contextId()),
              DesktopRuntimeProperties.bind(env)));
    }
  }

  private void validateKnownContexts(
      List<DesktopPersistenceSliceDescriptor> slices,
      java.util.Set<String> configuredContexts,
      String root) {
    java.util.Set<String> knownContexts =
        slices.stream()
            .map(DesktopPersistenceSliceDescriptor::contextId)
            .collect(java.util.stream.Collectors.toSet());
    List<String> unknownContexts =
        configuredContexts.stream()
            .filter(contextId -> !knownContexts.contains(contextId))
            .sorted()
            .toList();
    if (!unknownContexts.isEmpty()) {
      throw new IllegalStateException(
          "Unknown desktop persistence contexts under " + root + ": " + unknownContexts);
    }
  }

  private EffectiveFlywaySettings effectiveFlywaySettings(
      DesktopPersistenceSliceDescriptor slice,
      @Nullable FlywayProperties override,
      ConfigurableEnvironment env) {
    String propertyPrefix = "catnib.flyway.contexts." + slice.contextId();
    List<String> overrideLocations =
        override == null ? List.of() : sanitizeList(override.getLocations());
    List<String> locations =
        hasExplicitCollectionProperty(env, propertyPrefix + ".locations")
                && !overrideLocations.isEmpty()
            ? overrideLocations
            : slice.flywayLocations();
    List<String> schemas = override == null ? List.of() : sanitizeList(override.getSchemas());
    List<String> ignoreMigrationPatterns =
        override == null ? List.of() : sanitizeList(override.getIgnoreMigrationPatterns());
    String table =
        override != null && StringUtils.hasText(override.getTable())
            ? override.getTable()
            : slice.flywayHistoryTable();
    boolean baselineOnMigrate = override != null && override.isBaselineOnMigrate();
    return new EffectiveFlywaySettings(
        locations, schemas, ignoreMigrationPatterns, table, baselineOnMigrate);
  }

  private DataSourceProperties effectiveDataSourceProperties(
      DesktopPersistenceSliceDescriptor slice,
      @Nullable DataSourceProperties override,
      DesktopRuntimeProperties desktopRuntimeProperties) {
    DataSourceProperties properties = override != null ? override : new DataSourceProperties();
    if (!StringUtils.hasText(properties.getUrl())) {
      properties.setUrl(defaultSqliteUrl(slice.defaultSqliteDbFile(), desktopRuntimeProperties));
    }
    if (!StringUtils.hasText(properties.getDriverClassName())) {
      properties.setDriverClassName("org.sqlite.JDBC");
    }
    return properties;
  }

  String defaultSqliteUrl(
      String defaultSqliteDbFile, DesktopRuntimeProperties desktopRuntimeProperties) {
    return SQLITE_URL_PREFIX + desktopRuntimeProperties.sqliteDbPath(defaultSqliteDbFile);
  }

  private void runFlywayForSlice(
      EffectiveFlywaySettings flywaySettings, DataSourceProperties dsProps) {
    ensureSqliteDirectoryExists(dsProps.getUrl());

    try (CloseableMigrationDataSource dataSource = createMigrationDataSource(dsProps)) {
      var flywayConfig =
          Flyway.configure()
              .dataSource(dataSource)
              .locations(toLocations(flywaySettings.locations()))
              .baselineOnMigrate(flywaySettings.baselineOnMigrate());

      if (!CollectionUtils.isEmpty(flywaySettings.schemas())) {
        flywayConfig.schemas(flywaySettings.schemas().toArray(String[]::new));
      }
      if (StringUtils.hasText(flywaySettings.table())) {
        flywayConfig.table(flywaySettings.table());
      }
      if (!CollectionUtils.isEmpty(flywaySettings.ignoreMigrationPatterns())) {
        flywayConfig.ignoreMigrationPatterns(
            flywaySettings.ignoreMigrationPatterns().toArray(String[]::new));
      }

      flywayConfig.load().migrate();
    }
  }

  CloseableMigrationDataSource createMigrationDataSource(DataSourceProperties dsProps) {
    DriverManagerDataSource dataSource = new DriverManagerDataSource();
    dataSource.setDriverClassName(
        Objects.requireNonNull(dsProps.getDriverClassName(), "driverClassName"));
    dataSource.setUrl(dsProps.getUrl());
    dataSource.setUsername(dsProps.getUsername());
    dataSource.setPassword(dsProps.getPassword());
    return new CloseableMigrationDataSource(dataSource);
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
      DesktopPathSecurity.ensureOwnerOnlyDirectory(parent);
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
    if (CollectionUtils.isEmpty(locations)) {
      throw new IllegalStateException("Desktop Flyway locations must not be empty");
    }
    return locations.toArray(String[]::new);
  }

  private boolean hasExplicitCollectionProperty(
      ConfigurableEnvironment env, String propertyPrefix) {
    return env.containsProperty(propertyPrefix) || env.containsProperty(propertyPrefix + "[0]");
  }

  private List<String> sanitizeList(@Nullable List<String> values) {
    if (CollectionUtils.isEmpty(values)) {
      return List.of();
    }
    return values.stream().filter(StringUtils::hasText).map(String::trim).toList();
  }

  private record EffectiveFlywaySettings(
      List<String> locations,
      List<String> schemas,
      List<String> ignoreMigrationPatterns,
      String table,
      boolean baselineOnMigrate) {}

  static final class CloseableMigrationDataSource extends DelegatingDataSource
      implements AutoCloseable {

    private boolean closed;

    CloseableMigrationDataSource(DataSource targetDataSource) {
      super(targetDataSource);
    }

    @Override
    public void close() {
      this.closed = true;
    }

    boolean isClosed() {
      return closed;
    }
  }
}
