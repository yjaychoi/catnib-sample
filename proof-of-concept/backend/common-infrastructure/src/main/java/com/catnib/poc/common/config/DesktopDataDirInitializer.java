package com.catnib.poc.common.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile("desktop")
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
