package com.catnib.poc.platform.jpa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.platform.rls.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.SmartInstantiationAwareBeanPostProcessor;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.orm.jpa.AbstractEntityManagerFactoryBean;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.security.core.context.SecurityContextHolder;

class EmfBuildPhaseConfigTest {

  @AfterEach
  void tearDown() {
    SecurityTenantResolver.clearEmfBuildPhase();
    SecurityContextHolder.clearContext();
    TenantContext.clear();
  }

  @Test
  void successfulInitializationStillExitsNormally() {
    SmartInstantiationAwareBeanPostProcessor tracker =
        EmfBuildPhaseConfig.emfBuildPhaseTracker(new MockEnvironment(), null);
    AbstractEntityManagerFactoryBean emfBean = new NoOpEmfBean("validate");

    tracker.postProcessBeforeInitialization(emfBean, "testEmf");
    assertThat(SecurityTenantResolver.isEmfValidationPhase()).isTrue();

    tracker.postProcessAfterInitialization(emfBean, "testEmf");
    assertThat(SecurityTenantResolver.isEmfBuildPhase()).isFalse();
  }

  @Test
  void failedInitializationClearsTrackedBuildState() {
    try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
      context.register(FailingEmfContext.class);

      assertThatThrownBy(context::refresh)
          .isInstanceOf(Exception.class)
          .hasRootCauseInstanceOf(IllegalStateException.class)
          .hasMessageContaining("boom");
    }

    assertThat(SecurityTenantResolver.isEmfBuildPhase()).isFalse();
  }

  @Test
  void subsequentResolverCallsDoNotSeeValidationModeAfterFailedInitialization() {
    try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
      context.register(FailingEmfContext.class);
      assertThatThrownBy(context::refresh).isInstanceOf(Exception.class);
    }

    SecurityTenantResolver resolver = new SecurityTenantResolver();
    assertThatThrownBy(resolver::resolveCurrentTenantIdentifier)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("No tenant context");
  }

  @Configuration(proxyBeanMethods = false)
  @Import(EmfBuildPhaseConfig.class)
  static class FailingEmfContext {

    @Bean
    AbstractEntityManagerFactoryBean failingEmfBean() {
      return new FailingEmfBean("validate");
    }
  }

  static class NoOpEmfBean extends LocalContainerEntityManagerFactoryBean {

    NoOpEmfBean(String ddlAuto) {
      getJpaPropertyMap().put("hibernate.hbm2ddl.auto", ddlAuto);
    }
  }

  static final class FailingEmfBean extends NoOpEmfBean {

    FailingEmfBean(String ddlAuto) {
      super(ddlAuto);
    }

    @Override
    public void afterPropertiesSet() {
      throw new IllegalStateException("boom");
    }
  }
}
