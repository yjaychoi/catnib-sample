package com.catnib.poc.common.config;

import com.catnib.poc.common.config.FlywayContextsProperties.Context;
import com.catnib.poc.common.config.FlywayContextsProperties.Datasource;
import com.catnib.poc.common.config.FlywayContextsProperties.FlywaySettings;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import java.net.URL;
import java.net.URLClassLoader;

/**
 * Runs Flyway migrations before the ApplicationContext is refreshed, ensuring
 * tables exist before any JPA validation.
 */
public class EarlyFlywayInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    @Override
    public void initialize(ConfigurableApplicationContext applicationContext) {
        ConfigurableEnvironment env = applicationContext.getEnvironment();
        List<Context> contexts = resolveContexts(env);
        for (Context ctx : contexts) {
            runFlywayForContext(env, ctx);
        }
    }

    private void runFlywayForContext(Environment env, Context ctx) {
        Datasource dsProps = ctx.getDatasource();
        FlywaySettings flywayProps = ctx.getFlyway();

        ensureSqliteDirectoryExists(dsProps.getUrl());

        DataSource dataSource = DataSourceBuilder.create()
                .driverClassName(dsProps.getDriverClassName())
                .url(dsProps.getUrl())
                .username(Optional.ofNullable(dsProps.getUsername()).orElse(""))
                .password(Optional.ofNullable(dsProps.getPassword()).orElse(""))
                .build();

        var flywayConfig = Flyway.configure(selectClassLoaderForContext(ctx))
                .dataSource(dataSource)
                .locations(toLocations(flywayProps.getLocations()))
                .baselineOnMigrate(flywayProps.isBaselineOnMigrate());

        if (!flywayProps.getSchemas().isEmpty()) {
            flywayConfig.schemas(flywayProps.getSchemas().toArray(String[]::new));
        }
        if (StringUtils.hasText(flywayProps.getTable())) {
            flywayConfig.table(flywayProps.getTable());
        }
        if (!flywayProps.getIgnoreMigrationPatterns().isEmpty()) {
            flywayConfig.ignoreMigrationPatterns(
                    flywayProps.getIgnoreMigrationPatterns().toArray(String[]::new));
        }

        flywayConfig.load().migrate();
    }

    private ClassLoader selectClassLoaderForContext(Context ctx) {
        ClassLoader base = Thread.currentThread().getContextClassLoader();
        if (!(base instanceof URLClassLoader urlClassLoader)) {
            return base;
        }
        String marker = ctx.getName();
        List<URL> filtered = urlClassLoader.getURLs() == null ? List.of()
                : List.of(urlClassLoader.getURLs()).stream()
                        .filter(url -> {
                            String s = url.toString();
                            return s.contains("/" + marker + "/") || s.contains(marker);
                        })
                        .collect(Collectors.toList());
        if (filtered.isEmpty()) {
            // fallback to full classpath if filtering would break resolution
            return base;
        }
        return new URLClassLoader(filtered.toArray(URL[]::new), base.getParent());
    }

    private List<Context> resolveContexts(ConfigurableEnvironment env) {
        Binder binder = Binder.get(env);
        List<Context> contexts = binder.bind("catnib.flyway.contexts",
                Bindable.listOf(Context.class)).orElseGet(ArrayList::new);

        if (!contexts.isEmpty()) {
            return contexts;
        }
        return List.of(singleContextFromSpringDefaults(env));
    }

    private Context singleContextFromSpringDefaults(Environment env) {
        Context ctx = new Context();
        ctx.setName("default");

        Datasource datasource = new Datasource();
        datasource.setUrl(env.getProperty("spring.datasource.url"));
        datasource.setDriverClassName(env.getProperty("spring.datasource.driver-class-name"));
        datasource.setUsername(env.getProperty("spring.datasource.username", ""));
        datasource.setPassword(env.getProperty("spring.datasource.password", ""));
        ctx.setDatasource(datasource);

        FlywaySettings flyway = new FlywaySettings();
        flyway.setLocations(List.of(env.getProperty("spring.flyway.locations", "classpath:/db/migration/sqlite")));
        String schemas = env.getProperty("spring.flyway.schemas");
        if (StringUtils.hasText(schemas)) {
            flyway.setSchemas(List.of(StringUtils.commaDelimitedListToStringArray(schemas)));
        }
        flyway.setTable(env.getProperty("spring.flyway.table"));
        flyway.setBaselineOnMigrate(env.getProperty("spring.flyway.baseline-on-migrate", Boolean.class, false));
        ctx.setFlyway(flyway);
        return ctx;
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
