package com.catnib.poc.desktop.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.desktop.DesktopBundleApplication;
import java.util.Objects;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisReactiveAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.health.DataRedisHealthContributorAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.health.DataRedisReactiveHealthContributorAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceInitializationAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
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
  void desktopApplicationOwnsTypedBootstrapExclusions() {
    SpringBootApplication application =
        Objects.requireNonNull(
            AnnotatedElementUtils.findMergedAnnotation(
                DesktopBundleApplication.class, SpringBootApplication.class));

    assertThat(application.exclude())
        .containsExactlyInAnyOrder(
            DataSourceAutoConfiguration.class,
            DataSourceInitializationAutoConfiguration.class,
            DataSourceTransactionManagerAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            DataJpaRepositoriesAutoConfiguration.class,
            DataRedisAutoConfiguration.class,
            DataRedisReactiveAutoConfiguration.class,
            DataRedisHealthContributorAutoConfiguration.class,
            DataRedisReactiveHealthContributorAutoConfiguration.class,
            DataRedisRepositoriesAutoConfiguration.class);
  }

  private Properties loadApplicationYaml() {
    YamlPropertiesFactoryBean factory = new YamlPropertiesFactoryBean();
    factory.setResources(new ClassPathResource("application.yml"));
    factory.afterPropertiesSet();
    return Objects.requireNonNull(factory.getObject());
  }
}
