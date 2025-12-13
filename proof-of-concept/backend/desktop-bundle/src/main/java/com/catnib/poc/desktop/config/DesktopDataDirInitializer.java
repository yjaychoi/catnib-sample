package com.catnib.poc.desktop.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Ensures the desktop data directory (~/.catnib-poc) exists before any beans
 * are created.
 * <p>
 * Desktop-bundle specific: No @Profile needed since this is only in
 * desktop-bundle module.
 */
@Configuration
public class DesktopDataDirInitializer {

    @Bean
    public static BeanFactoryPostProcessor ensureDataDir() {
        return beanFactory -> {
            Path base = Path.of(System.getProperty("user.home"), ".catnib-poc");
            try {
                Files.createDirectories(base);
            } catch (IOException e) {
                throw new IllegalStateException("Failed to create data directory: " + base, e);
            }
        };
    }
}
