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
 * <p>Provides a custom {@link TransactionAttributeSource} that inherits the transaction manager
 * qualifier from class-level {@code @Transactional} annotations when method-level annotations lack
 * a qualifier.
 *
 * <p>This solves the issue where {@link SimpleJpaRepository}'s internal {@code @Transactional}
 * annotations lack a qualifier, causing {@code NoUniqueBeanDefinitionException} when multiple
 * transaction managers exist. SQLite repositories should be annotated with class-level:
 *
 * <ul>
 *   <li>{@code @Transactional("editorTransactionManager")} for editor repos
 *   <li>{@code @Transactional("tmTransactionManager")} for TM repos
 * </ul>
 */
@Configuration
class DesktopTransactionAttributeSourceConfig {

  /**
   * Custom transaction attribute source that inherits qualifiers from class-level annotations.
   *
   * <p>Named differently from Spring's default to avoid bean definition conflicts. Marked
   * {@code @Primary} so it wins when Spring injects by type.
   */
  @Bean("desktopTransactionAttributeSource")
  @Primary
  TransactionAttributeSource desktopTransactionAttributeSource() {
    return new ClassLevelQualifierInheritingTransactionAttributeSource();
  }

  /**
   * Transaction attribute source that inherits the transaction manager qualifier from class-level
   * {@code @Transactional} when method-level annotations don't specify one.
   */
  private static class ClassLevelQualifierInheritingTransactionAttributeSource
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

      // Look for class-level @Transactional with a qualifier
      String classQualifier = findClassLevelQualifier(targetClass);
      if (classQualifier == null || classQualifier.isEmpty()) {
        return attr; // No class-level qualifier, use default behavior
      }

      return new QualifiedTransactionAttribute(attr, classQualifier);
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
        return txAnnotation.transactionManager();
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
