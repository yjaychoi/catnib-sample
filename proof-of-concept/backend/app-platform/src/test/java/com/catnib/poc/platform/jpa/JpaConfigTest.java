package com.catnib.poc.platform.jpa;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;

class JpaConfigTest {

  @Test
  void ddlAutoCustomizerSetsValidate() {
    JpaConfig config = new JpaConfig();
    HibernatePropertiesCustomizer customizer = config.ddlAutoValidateCustomizer();
    Map<String, Object> props = new HashMap<>();

    customizer.customize(props);

    assertThat(props).containsEntry("hibernate.hbm2ddl.auto", "validate");
  }

  @Test
  void ddlAutoCustomizerIsConditionalOnValidateProperty() throws Exception {
    Method method = JpaConfig.class.getDeclaredMethod("ddlAutoValidateCustomizer");
    ConditionalOnProperty condition = method.getAnnotation(ConditionalOnProperty.class);

    assertThat(condition).isNotNull();
    assertThat(condition.name()).containsExactly("spring.jpa.hibernate.ddl-auto");
    assertThat(condition.havingValue()).isEqualTo("validate");
  }
}
