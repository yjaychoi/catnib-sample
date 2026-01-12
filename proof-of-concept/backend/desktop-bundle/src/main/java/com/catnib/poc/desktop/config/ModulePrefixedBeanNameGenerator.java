package com.catnib.poc.desktop.config;

import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.context.annotation.AnnotationBeanNameGenerator;

/**
 * Custom bean name generator that prefixes bean names with the module name.
 *
 * <p>When services are bundled together in desktop mode, beans from different modules may have the
 * same class name (e.g., {@code TmGrpcClient} in both editor-service and realtime-hub). This
 * generator automatically prefixes bean names with the module identifier extracted from the package
 * name, preventing conflicts.
 *
 * <p>Package naming convention: {@code com.catnib.poc.<module>.*}
 *
 * <p>Examples:
 *
 * <ul>
 *   <li>{@code com.catnib.poc.editor.infrastructure.grpc.TmGrpcClient} → {@code
 *       editor.tmGrpcClient}
 *   <li>{@code com.catnib.poc.realtime.usecase.CheckResourceAccess} → {@code
 *       realtime.checkResourceAccess}
 *   <li>{@code com.catnib.poc.tm.api.grpc.AuthorizationGrpcHandler} → {@code
 *       tm.authorizationGrpcHandler}
 * </ul>
 *
 * <p>Usage: Add this to your {@code @SpringBootApplication} or {@code @ComponentScan}:
 *
 * <pre>{@code
 * @ComponentScan(nameGenerator = ModulePrefixedBeanNameGenerator.class)
 * }</pre>
 */
public class ModulePrefixedBeanNameGenerator extends AnnotationBeanNameGenerator {

  private static final String BASE_PACKAGE = "com.catnib.poc.";

  @Override
  public String generateBeanName(BeanDefinition definition, BeanDefinitionRegistry registry) {
    String beanClassName = definition.getBeanClassName();
    if (beanClassName == null) {
      return super.generateBeanName(definition, registry);
    }

    // Check if bean has an explicit name annotation - don't override it
    if (definition instanceof AnnotatedBeanDefinition annotatedDef) {
      String explicitName = determineBeanNameFromAnnotation(annotatedDef);
      if (explicitName != null) {
        return explicitName;
      }
    }

    // Extract module name from package: com.catnib.poc.<module>.*
    if (beanClassName.startsWith(BASE_PACKAGE)) {
      String afterBase = beanClassName.substring(BASE_PACKAGE.length());
      int dotIndex = afterBase.indexOf('.');
      if (dotIndex > 0) {
        String module = afterBase.substring(0, dotIndex);
        // Get the simple class name and convert to bean naming convention
        String simpleName = beanClassName.substring(beanClassName.lastIndexOf('.') + 1);
        String beanName = Character.toLowerCase(simpleName.charAt(0)) + simpleName.substring(1);
        return module + "." + beanName;
      }
    }

    // Fall back to default behavior for other packages (e.g., common-infrastructure)
    return super.generateBeanName(definition, registry);
  }
}
