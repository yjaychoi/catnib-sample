package com.catnib.poc.realtime.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.realtime.RealtimeHubApplication;
import java.util.Objects;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.io.ClassPathResource;

class RuntimeApplicationYamlContractTest {

  @Test
  void runtimeYamlDoesNotOwnProfilesOrExcludeStrings() {
    Properties properties = loadApplicationYaml();

    assertThat(properties).doesNotContainKey("spring.profiles.active");
    assertThat(properties.stringPropertyNames())
        .noneMatch(
            key ->
                key.equals("spring.autoconfigure.exclude")
                    || key.startsWith("spring.autoconfigure.exclude["));
  }

  @Test
  void realtimeApplicationOwnsTypedBootstrapExclusions() {
    SpringBootApplication application =
        Objects.requireNonNull(
            AnnotatedElementUtils.findMergedAnnotation(
                RealtimeHubApplication.class, SpringBootApplication.class));

    assertThat(application.exclude())
        .containsExactlyInAnyOrder(
            DataSourceAutoConfiguration.class,
            JdbcTemplateAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            FlywayAutoConfiguration.class,
            DataJpaRepositoriesAutoConfiguration.class);
  }

  private Properties loadApplicationYaml() {
    YamlPropertiesFactoryBean factory = new YamlPropertiesFactoryBean();
    factory.setResources(new ClassPathResource("application.yml"));
    factory.afterPropertiesSet();
    return Objects.requireNonNull(factory.getObject());
  }
}
