package com.catnib.poc.editor.config;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Registers the canonical editor transaction-manager alias without creating a second manager. */
@Configuration(proxyBeanMethods = false)
class EditorTransactionManagerAliasConfig {

  static final String EDITOR_TRANSACTION_MANAGER_ALIAS = "editorTransactionManager";
  private static final String DEFAULT_TRANSACTION_MANAGER_BEAN = "transactionManager";

  @Bean
  static BeanFactoryPostProcessor editorTransactionManagerAliasPostProcessor() {
    return beanFactory ->
        registerAliasIfPresent(
            beanFactory, DEFAULT_TRANSACTION_MANAGER_BEAN, EDITOR_TRANSACTION_MANAGER_ALIAS);
  }

  private static void registerAliasIfPresent(
      ConfigurableListableBeanFactory beanFactory, String beanName, String alias) {
    if (beanFactory.containsBean(alias) || !beanFactory.containsBean(beanName)) {
      return;
    }
    beanFactory.registerAlias(beanName, alias);
  }
}
