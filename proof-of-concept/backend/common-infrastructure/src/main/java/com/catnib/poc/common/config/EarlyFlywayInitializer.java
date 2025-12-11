package com.catnib.poc.common.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.boot.flyway.autoconfigure.FlywayProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

/**
 * Runs Flyway migrations before the ApplicationContext is refreshed, ensuring
 * tables exist before any JPA validation.
 */
public class EarlyFlywayInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    @Override
    public void initialize(ConfigurableApplicationContext applicationContext) {
        ConfigurableEnvironment env = applicationContext.getEnvironment();

        // Only run for desktop profile
        if (!env.matchesProfiles("desktop")) {
            return;
        }

        Binder binder = Binder.get(env);

        Map<String, FlywayProperties> flywayContexts = binder
                .bind("catnib.flyway.contexts", Bindable.mapOf(String.class, FlywayProperties.class))
                .orElseGet(HashMap::new);
        Map<String, DataSourceProperties> datasourceContexts = binder
                .bind("catnib.datasource.contexts", Bindable.mapOf(String.class, DataSourceProperties.class))
                .orElseGet(HashMap::new);

        if (flywayContexts.isEmpty() || datasourceContexts.isEmpty()) {
            return;
        }

        flywayContexts.forEach((name, flywayProps) -> {
            DataSourceProperties dsProps = datasourceContexts.get(name);
            if (dsProps != null) {
                runFlywayForContext(flywayProps, dsProps);
            }
        });
    }

    private void runFlywayForContext(FlywayProperties flywayProps, DataSourceProperties dsProps) {
        ensureSqliteDirectoryExists(dsProps.getUrl());

        DataSource dataSource = dsProps.initializeDataSourceBuilder().build();

        var flywayConfig = Flyway.configure()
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

    private void ensureSqliteDirectoryExists(String url) {
        if (!StringUtils.hasText(url) || !url.startsWith("jdbc:sqlite:")) {
            return;
        }
        Path dbPath = Path.of(url.substring("jdbc:sqlite:".length()));
        try {
            Files.createDirectories(dbPath.getParent());
        } catch (Exception ignored) {
            // best-effort; will fail later if not writable
        }
    }

    private String[] toLocations(List<String> locations) {
        List<String> effective = CollectionUtils.isEmpty(locations) ? List.of() : locations;
        List<String> chosen = effective.isEmpty() ? List.of("classpath:/db/migration/sqlite") : effective;
        return chosen.toArray(String[]::new);
    }
}
