package com.catnib.poc.desktop.config;

import com.catnib.poc.platform.desktop.DesktopModuleDescriptorLoader;
import com.catnib.poc.platform.desktop.DesktopPersistenceSliceDescriptor;
import java.lang.reflect.Method;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.DelegatingTransactionAttribute;
import org.springframework.transaction.interceptor.TransactionAttribute;
import org.springframework.transaction.interceptor.TransactionAttributeSource;

/**
 * Customizes desktop transaction-manager inference using declared desktop persistence slices.
 *
 * <p>The router preserves the current resolution order:
 *
 * <ol>
 *   <li>Explicit qualifier in {@code @Transactional("qualifier")}
 *   <li>Class-level qualifier on repositories extending {@link SimpleJpaRepository}
 *   <li>Package-prefix inference from desktop module descriptors
 * </ol>
 */
@Configuration(proxyBeanMethods = false)
@EnableTransactionManagement
class DesktopTransactionAttributeSourceConfig {

  @Bean("desktopTransactionAttributeSource")
  @Primary
  TransactionAttributeSource desktopTransactionAttributeSource() {
    ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
    Map<String, String> txManagersByPackagePrefix = buildTxManagersByPackagePrefix(classLoader);
    return new PackageAwareTransactionAttributeSource(txManagersByPackagePrefix);
  }

  static Map<String, String> buildTxManagersByPackagePrefix(ClassLoader classLoader) {
    Map<String, String> txManagersByPackagePrefix = new LinkedHashMap<>();
    for (DesktopPersistenceSliceDescriptor slice :
        DesktopModuleDescriptorLoader.load(classLoader).stream()
            .flatMap(descriptor -> descriptor.persistenceSlices().stream())
            .sorted(
                Comparator.comparingInt(
                        (DesktopPersistenceSliceDescriptor slice) ->
                            slice.transactionalPackagePrefixes().stream()
                                .mapToInt(String::length)
                                .max()
                                .orElse(0))
                    .reversed())
            .toList()) {
      for (String packagePrefix : slice.transactionalPackagePrefixes()) {
        txManagersByPackagePrefix.put(packagePrefix, slice.transactionManagerBeanName());
      }
    }
    return Map.copyOf(txManagersByPackagePrefix);
  }

  private static class PackageAwareTransactionAttributeSource
      implements TransactionAttributeSource {

    private final org.springframework.transaction.annotation.AnnotationTransactionAttributeSource
        delegate =
            new org.springframework.transaction.annotation.AnnotationTransactionAttributeSource();

    private final Map<String, String> txManagersByPackagePrefix;

    private PackageAwareTransactionAttributeSource(Map<String, String> txManagersByPackagePrefix) {
      this.txManagersByPackagePrefix = txManagersByPackagePrefix;
    }

    @Override
    public boolean isCandidateClass(Class<?> targetClass) {
      return delegate.isCandidateClass(targetClass);
    }

    @Override
    public @Nullable TransactionAttribute getTransactionAttribute(
        Method method, @Nullable Class<?> targetClass) {
      TransactionAttribute attr = delegate.getTransactionAttribute(method, targetClass);
      if (attr == null || targetClass == null) {
        return attr;
      }
      if (attr.getQualifier() != null && !attr.getQualifier().isEmpty()) {
        return attr;
      }

      String qualifier = findClassLevelQualifier(targetClass);
      if (qualifier == null || qualifier.isEmpty()) {
        qualifier = inferQualifierFromPackage(targetClass);
      }
      if (qualifier == null || qualifier.isEmpty()) {
        return attr;
      }
      return new QualifiedTransactionAttribute(attr, qualifier);
    }

    private static @Nullable String findClassLevelQualifier(Class<?> targetClass) {
      Transactional txAnnotation = AnnotationUtils.findAnnotation(targetClass, Transactional.class);
      if (txAnnotation == null) {
        return null;
      }
      if (txAnnotation.value() != null && !txAnnotation.value().isEmpty()) {
        return txAnnotation.value();
      }
      if (txAnnotation.transactionManager() != null
          && !txAnnotation.transactionManager().isEmpty()) {
        return txAnnotation.transactionManager();
      }
      return null;
    }

    private @Nullable String inferQualifierFromPackage(Class<?> targetClass) {
      String packageName = targetClass.getPackageName();
      return txManagersByPackagePrefix.entrySet().stream()
          .filter(entry -> packageName.startsWith(entry.getKey()))
          .max(Comparator.comparingInt(entry -> entry.getKey().length()))
          .map(Map.Entry::getValue)
          .orElse(null);
    }
  }

  private static class QualifiedTransactionAttribute extends DelegatingTransactionAttribute {

    private final String qualifier;

    private QualifiedTransactionAttribute(TransactionAttribute targetAttribute, String qualifier) {
      super(targetAttribute);
      this.qualifier = qualifier;
    }

    @Override
    public @Nullable String getQualifier() {
      return qualifier;
    }
  }
}
