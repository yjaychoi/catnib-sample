package com.catnib.poc.common.jpa;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.config.SmartInstantiationAwareBeanPostProcessor;
import org.springframework.boot.jpa.autoconfigure.JpaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.orm.jpa.AbstractEntityManagerFactoryBean;

/**
 * Tracks EMF build phases for multi-tenant resolver fallback logic.
 *
 * <p>Uses ThreadLocal per-bean-name tracking to ensure:
 *
 * <ul>
 *   <li>EMF builds on different threads don't interfere
 *   <li>Multiple EMFs (desktop has 2) are tracked independently
 *   <li>No global cleanup timing issues
 * </ul>
 */
@Configuration
public class EmfBuildPhaseConfig {

  private static final Logger log = LoggerFactory.getLogger(EmfBuildPhaseConfig.class);

  @Bean
  static SmartInstantiationAwareBeanPostProcessor emfBuildPhaseTracker(
      org.springframework.core.env.Environment environment, @Nullable JpaProperties jpaProperties) {
    return new SmartInstantiationAwareBeanPostProcessor() {
      @Override
      public Object postProcessBeforeInitialization(Object bean, String beanName)
          throws BeansException {
        if (bean instanceof AbstractEntityManagerFactoryBean emfBean) {
          Object ddlAuto = emfBean.getJpaPropertyMap().get("hibernate.hbm2ddl.auto");
          String ddlAutoStr = ddlAuto != null ? ddlAuto.toString() : null;
          if (ddlAutoStr == null) {
            ddlAutoStr = environment.getProperty("spring.jpa.hibernate.ddl-auto");
          }
          if (ddlAutoStr == null && jpaProperties != null) {
            ddlAutoStr = jpaProperties.getProperties().get("hibernate.hbm2ddl.auto");
          }
          SecurityTenantResolver.enterEmfBuild(beanName, ddlAutoStr);
        }
        return bean;
      }

      @Override
      public Object postProcessAfterInitialization(Object bean, String beanName)
          throws BeansException {
        if (bean instanceof AbstractEntityManagerFactoryBean) {
          SecurityTenantResolver.exitEmfBuild(beanName);
        }
        return bean;
      }
    };
  }

  /**
   * Destruction callback to clean up ThreadLocal on context close.
   *
   * <p>Prevents memory leaks in test scenarios with multiple context reloads.
   */
  @Bean
  DisposableBean emfBuildPhaseCleanup() {
    return () -> {
      if (SecurityTenantResolver.isEmfBuildPhase()) {
        log.warn("EMF build phase still active at context close - clearing");
        SecurityTenantResolver.clearEmfBuildPhase();
      }
    };
  }
}
