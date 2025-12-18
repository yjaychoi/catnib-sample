package com.catnib.poc.desktop.config;

import java.lang.reflect.Method;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.DelegatingTransactionAttribute;
import org.springframework.transaction.interceptor.TransactionAttribute;
import org.springframework.transaction.interceptor.TransactionAttributeSource;

/**
 * Customizes transaction handling for desktop bundle with multiple transaction managers.
 *
 * <p>Provides a custom {@link TransactionAttributeSource} that determines the transaction manager:
 *
 * <ol>
 *   <li>From explicit qualifier in {@code @Transactional("qualifier")}
 *   <li>From class-level {@code @Transactional} annotation (for repositories)
 *   <li>From package name (for use cases and other services)
 * </ol>
 *
 * <p>This solves the issue where {@link SimpleJpaRepository}'s internal {@code @Transactional}
 * annotations lack a qualifier, causing {@code NoUniqueBeanDefinitionException} when multiple
 * transaction managers exist.
 *
 * <p>Package-based rules:
 *
 * <ul>
 *   <li>{@code com.catnib.poc.editor.*} → {@code editorTransactionManager}
 *   <li>{@code com.catnib.poc.tm.*} → {@code tmTransactionManager}
 * </ul>
 */
@Configuration
class DesktopTransactionAttributeSourceConfig {

  private static final String EDITOR_PACKAGE_PREFIX = "com.catnib.poc.editor";
  private static final String TM_PACKAGE_PREFIX = "com.catnib.poc.tm";
  private static final String EDITOR_TX_MANAGER = "editorTransactionManager";
  private static final String TM_TX_MANAGER = "tmTransactionManager";

  /**
   * Custom transaction attribute source that determines qualifiers from annotations or packages.
   *
   * <p>Named differently from Spring's default to avoid bean definition conflicts. Marked
   * {@code @Primary} so it wins when Spring injects by type.
   */
  @Bean("desktopTransactionAttributeSource")
  @Primary
  TransactionAttributeSource desktopTransactionAttributeSource() {
    return new PackageAwareTransactionAttributeSource();
  }

  /**
   * Transaction attribute source that determines the transaction manager qualifier from:
   *
   * <ol>
   *   <li>Explicit qualifier in annotation
   *   <li>Class-level @Transactional annotation
   *   <li>Package name inference
   * </ol>
   */
  private static class PackageAwareTransactionAttributeSource
      implements TransactionAttributeSource {

    private final org.springframework.transaction.annotation.AnnotationTransactionAttributeSource
        delegate =
            new org.springframework.transaction.annotation.AnnotationTransactionAttributeSource();

    @Override
    public boolean isCandidateClass(Class<?> targetClass) {
      return delegate.isCandidateClass(targetClass);
    }

    @Override
    public @Nullable TransactionAttribute getTransactionAttribute(
        Method method, @Nullable Class<?> targetClass) {
      TransactionAttribute attr = delegate.getTransactionAttribute(method, targetClass);

      // If no transaction attribute or no target class, return as-is
      if (attr == null || targetClass == null) {
        return attr;
      }

      // If already has a qualifier, don't override
      if (attr.getQualifier() != null && !attr.getQualifier().isEmpty()) {
        return attr;
      }

      // Try to find qualifier from class-level annotation
      String qualifier = findClassLevelQualifier(targetClass);

      // Fall back to package-based inference
      if (qualifier == null || qualifier.isEmpty()) {
        qualifier = inferQualifierFromPackage(targetClass);
      }

      if (qualifier == null || qualifier.isEmpty()) {
        return attr; // No qualifier found, use default behavior
      }

      return new QualifiedTransactionAttribute(attr, qualifier);
    }

    private static @Nullable String findClassLevelQualifier(Class<?> targetClass) {
      // Check the target class and its superclasses for @Transactional
      Transactional txAnnotation = AnnotationUtils.findAnnotation(targetClass, Transactional.class);
      if (txAnnotation != null) {
        // Check 'value' attribute first (shorthand for transactionManager)
        String value = txAnnotation.value();
        if (value != null && !value.isEmpty()) {
          return value;
        }
        // Fall back to 'transactionManager' attribute
        String txManager = txAnnotation.transactionManager();
        if (txManager != null && !txManager.isEmpty()) {
          return txManager;
        }
      }
      return null;
    }

    private static @Nullable String inferQualifierFromPackage(Class<?> targetClass) {
      String packageName = targetClass.getPackageName();
      if (packageName.startsWith(EDITOR_PACKAGE_PREFIX)) {
        return EDITOR_TX_MANAGER;
      } else if (packageName.startsWith(TM_PACKAGE_PREFIX)) {
        return TM_TX_MANAGER;
      }
      return null;
    }
  }

  private static class QualifiedTransactionAttribute extends DelegatingTransactionAttribute {

    private final String qualifier;

    QualifiedTransactionAttribute(TransactionAttribute targetAttribute, String qualifier) {
      super(targetAttribute);
      this.qualifier = qualifier;
    }

    @Override
    public @Nullable String getQualifier() {
      return qualifier;
    }
  }
}
