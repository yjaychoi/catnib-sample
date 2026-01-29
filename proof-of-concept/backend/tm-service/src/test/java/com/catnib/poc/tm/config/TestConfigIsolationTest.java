package com.catnib.poc.tm.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

class TestConfigIsolationTest {

  @Test
  void testProfileYamlIsExplicitlyGated() throws IOException {
    YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
    ClassPathResource resource = new ClassPathResource("application-saas.yml");
    List<PropertySource<?>> sources = loader.load("application-saas", resource);

    assertThat(sources).isNotEmpty();
    PropertySource<?> source = sources.get(0);

    assertThat(source.getProperty("spring.config.activate.on-profile")).isEqualTo("test");
    assertThat(source.getProperty("spring.kafka.bootstrap-servers")).isEqualTo("localhost:9999");
    assertThat(source.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("create-drop");
  }
}
