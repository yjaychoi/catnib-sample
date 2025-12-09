package com.catnib.poc.editor.config;

import org.flywaydb.core.Flyway;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Runs Flyway migrations before the ApplicationContext is refreshed, ensuring
 * tables exist before any JPA validation.
 */
public class EarlyFlywayInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    @Override
    public void initialize(ConfigurableApplicationContext applicationContext) {
        Environment env = applicationContext.getEnvironment();

        String url = env.getProperty("spring.datasource.url");
        if (url != null && url.startsWith("jdbc:sqlite:")) {
            Path dbPath = Path.of(url.substring("jdbc:sqlite:".length()));
            try {
                Files.createDirectories(dbPath.getParent());
            } catch (Exception ignored) {
                // best-effort; will fail later if not writable
            }
        }

        DataSource dataSource = DataSourceBuilder.create()
                .driverClassName(env.getProperty("spring.datasource.driver-class-name"))
                .url(url)
                .username(Optional.ofNullable(env.getProperty("spring.datasource.username")).orElse(""))
                .password(Optional.ofNullable(env.getProperty("spring.datasource.password")).orElse(""))
                .build();

        String schemasProp = env.getProperty("spring.flyway.schemas");

        var flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations(env.getProperty("spring.flyway.locations", "classpath:/db/migration/sqlite"))
                .baselineOnMigrate(env.getProperty("spring.flyway.baseline-on-migrate", Boolean.class, false));

        if (StringUtils.hasText(schemasProp)) {
            flyway.schemas(StringUtils.commaDelimitedListToStringArray(schemasProp));
        }

        flyway.load().migrate();
    }
}
