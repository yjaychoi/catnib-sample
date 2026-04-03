package com.catnib.poc.desktop.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.desktop.DesktopBundleApplication;
import com.catnib.poc.documentio.DocumentIoServiceApplication;
import com.catnib.poc.editor.EditorServiceApplication;
import com.catnib.poc.platform.AppPlatformPackageMarker;
import com.catnib.poc.platform.config.AppPlatformAutoConfiguration;
import com.catnib.poc.platform.desktop.DesktopModuleDescriptorLoader;
import com.catnib.poc.platform.security.DesktopRequestAuthState;
import com.catnib.poc.realtime.RealtimeHubApplication;
import com.catnib.poc.tm.TmServiceApplication;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Role;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RestController;

class RuntimeWiringOwnershipTest {

  @Test
  void runtimeApplicationsOnlyScanTheirOwnLocalPackages() {
    assertLocalScan(EditorServiceApplication.class, EditorServiceApplication.class);
    assertLocalScan(DocumentIoServiceApplication.class, DocumentIoServiceApplication.class);
    assertLocalScan(TmServiceApplication.class, TmServiceApplication.class);
    assertLocalScan(RealtimeHubApplication.class, RealtimeHubApplication.class);
    assertLocalScan(DesktopBundleApplication.class, DesktopBundleApplication.class);
  }

  @Test
  void appPlatformAutoConfigurationOwnsSharedComponentScan() {
    ComponentScan scan = AppPlatformAutoConfiguration.class.getAnnotation(ComponentScan.class);

    assertThat(scan).isNotNull();
    assertThat(scan.basePackageClasses()).containsExactly(AppPlatformPackageMarker.class);
    assertThat(scan.basePackages()).isEmpty();
    assertHasAutoConfigurationExclusion(scan);
  }

  @Test
  void appPlatformPackageDoesNotOwnProductionRestControllers() {
    List<Class<?>> offendingControllers =
        new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(AppPlatformPackageMarker.class.getPackageName())
                .stream()
                .filter(javaClass -> isRestController(javaClass.reflect()))
                .<Class<?>>map(javaClass -> javaClass.reflect())
                .toList();

    assertThat(offendingControllers)
        .withFailMessage(
            "Shared app-platform packages must not own production REST controllers: %s",
            offendingControllers)
        .isEmpty();
  }

  @Test
  void appPlatformDoesNotOwnDesktopRuntimeImplementations() {
    List<Class<?>> offendingClasses =
        new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(AppPlatformPackageMarker.class.getPackageName())
                .stream()
                .filter(
                    javaClass ->
                        javaClass.getSimpleName().equals("DesktopSecurityConfig")
                            || javaClass.getSimpleName().equals("DesktopSecurityFilter")
                            || javaClass.getSimpleName().equals("InMemoryFallbackCleanupConfig")
                            || javaClass
                                .getSimpleName()
                                .equals("InMemoryDistributedRateLimiterCleanupLifecycle")
                            || (DesktopRequestAuthState.class.isAssignableFrom(javaClass.reflect())
                                && !javaClass.reflect().equals(DesktopRequestAuthState.class)))
                .<Class<?>>map(javaClass -> javaClass.reflect())
                .toList();

    assertThat(offendingClasses)
        .withFailMessage(
            "app-platform must not own desktop runtime implementations: %s", offendingClasses)
        .isEmpty();
  }

  @Test
  void transactionalProductionClassesLiveUnderOwnedPackagePrefixesOrUseExplicitQualifiers() {
    Set<String> ownedPrefixes =
        DesktopModuleDescriptorLoader.load(Thread.currentThread().getContextClassLoader()).stream()
            .flatMap(descriptor -> descriptor.persistenceSlices().stream())
            .flatMap(slice -> slice.transactionalPackagePrefixes().stream())
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    List<Class<?>> offendingClasses =
        new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.catnib.poc")
                .stream()
                .<Class<?>>map(javaClass -> javaClass.reflect())
                .filter(RuntimeWiringOwnershipTest::hasTransactionalBehavior)
                .filter(
                    candidate ->
                        ownedPrefixes.stream()
                                .noneMatch(prefix -> candidate.getPackageName().startsWith(prefix))
                            && !hasExplicitTransactionManagerQualifier(candidate))
                .toList();

    assertThat(offendingClasses)
        .withFailMessage(
            "Transactional production classes must live under owned package prefixes or use explicit qualifiers: %s",
            offendingClasses)
        .isEmpty();
  }

  @Test
  void bootstrapInitializersInjectQualifiedTransactionManagersInsteadOfMapProbing() {
    assertQualifiedTransactionManagerParameter(
        "com.catnib.poc.editor.infrastructure.seed.ProjectDataInitializer",
        "bootstrapProjects",
        "editorTransactionManager");
    assertQualifiedTransactionManagerParameter(
        "com.catnib.poc.tm.infrastructure.seed.TranslationMemoryDataInitializer",
        "bootstrapTranslationMemories",
        "tmTransactionManager");
    assertQualifiedTransactionManagerParameter(
        "com.catnib.poc.tm.infrastructure.seed.TranslationUnitDataInitializer",
        "bootstrapTranslationUnits",
        "tmTransactionManager");
  }

  @Test
  void desktopPersistenceConfigIsNonProxiedInfrastructure() {
    try {
      Class<?> desktopPersistenceConfig =
          Class.forName("com.catnib.poc.desktop.config.DesktopPersistenceConfig");

      Configuration configuration = desktopPersistenceConfig.getAnnotation(Configuration.class);
      assertThat(configuration).isNotNull();
      assertThat(configuration.proxyBeanMethods()).isFalse();

      Role role = desktopPersistenceConfig.getAnnotation(Role.class);
      assertThat(role).isNotNull();
      assertThat(role.value()).isEqualTo(BeanDefinition.ROLE_INFRASTRUCTURE);
    } catch (ClassNotFoundException e) {
      throw new AssertionError("Failed to inspect DesktopPersistenceConfig", e);
    }
  }

  private static void assertLocalScan(
      Class<?> configurationClass, Class<?> expectedBasePackageClass) {
    ComponentScan scan = configurationClass.getAnnotation(ComponentScan.class);

    assertThat(scan).isNotNull();
    assertThat(scan.basePackageClasses()).containsExactly(expectedBasePackageClass);
    assertThat(scan.basePackages()).isEmpty();
    assertHasTypeExcludeFilter(scan);
    assertHasAutoConfigurationExclusion(scan);
  }

  private static void assertHasTypeExcludeFilter(ComponentScan scan) {
    assertThat(Arrays.stream(scan.excludeFilters()))
        .anySatisfy(
            filter -> {
              assertThat(filter.type()).isEqualTo(FilterType.CUSTOM);
              assertThat(filter.classes()).contains(TypeExcludeFilter.class);
            });
  }

  private static void assertHasAutoConfigurationExclusion(ComponentScan scan) {
    assertThat(Arrays.stream(scan.excludeFilters()))
        .anySatisfy(
            filter -> {
              assertThat(filter.type()).isEqualTo(FilterType.ANNOTATION);
              assertThat(filter.classes()).contains(AutoConfiguration.class);
            });
  }

  private static boolean isRestController(Class<?> candidate) {
    return Arrays.stream(candidate.getAnnotations())
        .map(java.lang.annotation.Annotation::annotationType)
        .anyMatch(
            annotationType ->
                annotationType.equals(RestController.class)
                    || annotationType.isAnnotationPresent(RestController.class));
  }

  private static boolean hasTransactionalBehavior(Class<?> candidate) {
    if (candidate.isAnnotationPresent(Transactional.class)) {
      return true;
    }
    return Arrays.stream(candidate.getDeclaredMethods())
        .anyMatch(method -> method.isAnnotationPresent(Transactional.class));
  }

  private static boolean hasExplicitTransactionManagerQualifier(Class<?> candidate) {
    Transactional classLevel = candidate.getAnnotation(Transactional.class);
    if (hasExplicitQualifier(classLevel)) {
      return true;
    }
    return Arrays.stream(candidate.getDeclaredMethods())
        .map(method -> method.getAnnotation(Transactional.class))
        .anyMatch(RuntimeWiringOwnershipTest::hasExplicitQualifier);
  }

  private static boolean hasExplicitQualifier(@Nullable Transactional transactional) {
    return transactional != null
        && ((!transactional.value().isBlank()) || (!transactional.transactionManager().isBlank()));
  }

  private static void assertQualifiedTransactionManagerParameter(
      String className, String methodName, String expectedQualifier) {
    try {
      Class<?> initializerClass = Class.forName(className);
      java.lang.reflect.Method beanMethod =
          Arrays.stream(initializerClass.getDeclaredMethods())
              .filter(method -> method.getName().equals(methodName))
              .findFirst()
              .orElseThrow(
                  () ->
                      new AssertionError(
                          "Expected bean method %s on %s".formatted(methodName, className)));

      assertThat(Arrays.asList(beanMethod.getParameterTypes())).doesNotContain(java.util.Map.class);

      java.lang.reflect.Parameter transactionManagerParameter =
          Arrays.stream(beanMethod.getParameters())
              .filter(
                  parameter ->
                      parameter.getType().equals(PlatformTransactionManager.class)
                          || (parameter.getType().equals(ObjectProvider.class)
                              && parameter
                                  .getParameterizedType()
                                  .getTypeName()
                                  .contains(PlatformTransactionManager.class.getName())))
              .findFirst()
              .orElseThrow(
                  () ->
                      new AssertionError(
                          "Expected explicit transaction-manager wiring parameter on "
                              + initializerClass.getName()
                              + "#"
                              + beanMethod.getName()));

      Qualifier qualifier = transactionManagerParameter.getAnnotation(Qualifier.class);
      assertThat(qualifier).isNotNull();
      assertThat(qualifier.value()).isEqualTo(expectedQualifier);
      assertThat(transactionManagerParameter.getParameterizedType().getTypeName())
          .contains(PlatformTransactionManager.class.getName());
    } catch (ClassNotFoundException e) {
      throw new AssertionError("Failed to inspect " + className, e);
    }
  }
}
