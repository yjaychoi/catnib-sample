package com.catnib.poc.common.config;

import com.catnib.poc.common.event.InMemoryEventBus;
import com.catnib.poc.common.event.KafkaEventBus;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Import;

@AutoConfiguration
@EnableConfigurationProperties(FlywayContextsProperties.class)
@Import({
                EarlyFlywayInitializer.class,
                FlywayJpaDependencyConfig.class,
                DesktopDataDirInitializer.class,
                InMemoryEventBus.class,
                KafkaEventBus.class
})
public class CommonInfrastructureAutoConfiguration {
}
