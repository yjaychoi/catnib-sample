package com.catnib.poc.editor.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Objects;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

class RuntimeApplicationYamlContractTest {

  @Test
  void runtimeYamlDoesNotOwnActiveProfile() {
    assertThat(loadApplicationYaml()).doesNotContainKey("spring.profiles.active");
  }

  private Properties loadApplicationYaml() {
    YamlPropertiesFactoryBean factory = new YamlPropertiesFactoryBean();
    factory.setResources(new ClassPathResource("application.yml"));
    factory.afterPropertiesSet();
    return Objects.requireNonNull(factory.getObject());
  }
}
