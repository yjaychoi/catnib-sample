package com.catnib.poc.platform.desktop;

import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.context.annotation.AnnotationBeanNameGenerator;

/**
 * Custom bean name generator that prefixes bean names with the module name.
 *
 * <p>When services are bundled together in desktop mode, beans from different modules may have the
 * same class name. This generator automatically prefixes bean names with the module identifier
 * extracted from the package name, preventing conflicts.
 */
public class ModulePrefixedBeanNameGenerator extends AnnotationBeanNameGenerator {

  private static final String BASE_PACKAGE = "com.catnib.poc.";

  @Override
  public String generateBeanName(BeanDefinition definition, BeanDefinitionRegistry registry) {
    String beanClassName = definition.getBeanClassName();
    if (beanClassName == null) {
      return super.generateBeanName(definition, registry);
    }

    if (definition instanceof AnnotatedBeanDefinition annotatedDef) {
      String explicitName = determineBeanNameFromAnnotation(annotatedDef);
      if (explicitName != null) {
        return explicitName;
      }
    }

    if (beanClassName.startsWith(BASE_PACKAGE)) {
      String afterBase = beanClassName.substring(BASE_PACKAGE.length());
      int dotIndex = afterBase.indexOf('.');
      if (dotIndex > 0) {
        String module = afterBase.substring(0, dotIndex);
        String simpleName = beanClassName.substring(beanClassName.lastIndexOf('.') + 1);
        String beanName = Character.toLowerCase(simpleName.charAt(0)) + simpleName.substring(1);
        return module + "." + beanName;
      }
    }

    return super.generateBeanName(definition, registry);
  }
}
