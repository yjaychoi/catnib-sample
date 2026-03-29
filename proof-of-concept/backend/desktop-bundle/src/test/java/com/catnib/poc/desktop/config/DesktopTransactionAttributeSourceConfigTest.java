package com.catnib.poc.desktop.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.editor.dto.project.CreateProjectCommand;
import com.catnib.poc.editor.usecase.project.CreateProject;
import com.catnib.poc.fixture.usecase.FixtureProbeService;
import com.catnib.poc.platform.desktop.DesktopPersistenceSliceDescriptor;
import com.catnib.poc.tm.dto.tm.CreateTranslationMemoryCommand;
import com.catnib.poc.tm.usecase.tm.CreateTranslationMemory;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.Role;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAttribute;
import org.springframework.transaction.interceptor.TransactionAttributeSource;

class DesktopTransactionAttributeSourceConfigTest {

  private final TransactionAttributeSource txAttributeSource =
      DesktopTransactionAttributeSourceConfig.desktopTransactionAttributeSource();

  @Test
  @DisplayName("should expose desktop transaction attribute source as static infrastructure bean")
  void shouldExposeDesktopTransactionAttributeSourceAsStaticInfrastructureBean()
      throws NoSuchMethodException {
    Method beanMethod =
        DesktopTransactionAttributeSourceConfig.class.getDeclaredMethod(
            "desktopTransactionAttributeSource");

    assertThat(Modifier.isStatic(beanMethod.getModifiers())).isTrue();
    Role role = beanMethod.getAnnotation(Role.class);
    assertThat(role).isNotNull();
    assertThat(role.value()).isEqualTo(BeanDefinition.ROLE_INFRASTRUCTURE);
  }

  @Test
  @DisplayName("should infer tmTransactionManager for TM use cases with unqualified @Transactional")
  void shouldInferTmTransactionManagerForTmUseCase() throws NoSuchMethodException {
    Method method =
        CreateTranslationMemory.class.getMethod("execute", CreateTranslationMemoryCommand.class);

    TransactionAttribute attr =
        txAttributeSource.getTransactionAttribute(method, CreateTranslationMemory.class);

    TransactionAttribute resolvedAttr = Objects.requireNonNull(attr);
    assertThat(resolvedAttr.getQualifier()).isEqualTo("tmTransactionManager");
  }

  @Test
  @DisplayName(
      "should infer editorTransactionManager for editor use cases with unqualified @Transactional")
  void shouldInferEditorTransactionManagerForEditorUseCase() throws NoSuchMethodException {
    Method method = CreateProject.class.getMethod("execute", CreateProjectCommand.class);

    TransactionAttribute attr =
        txAttributeSource.getTransactionAttribute(method, CreateProject.class);

    TransactionAttribute resolvedAttr = Objects.requireNonNull(attr);
    assertThat(resolvedAttr.getQualifier()).isEqualTo("editorTransactionManager");
  }

  @Test
  @DisplayName("should derive transaction manager package prefixes from desktop descriptors")
  void shouldBuildTransactionManagerMapFromDesktopDescriptors() {
    var mapping =
        DesktopTransactionAttributeSourceConfig.buildTxManagersByPackagePrefix(
            Thread.currentThread().getContextClassLoader());

    assertThat(mapping)
        .containsEntry("com.catnib.poc.fixture", "fixtureTransactionManager")
        .containsEntry("com.catnib.poc.editor", "editorTransactionManager")
        .containsEntry("com.catnib.poc.tm", "tmTransactionManager");
  }

  @Test
  @DisplayName("should infer fixtureTransactionManager for descriptor-driven test fixture services")
  void shouldInferFixtureTransactionManagerForFixtureUseCase() throws NoSuchMethodException {
    Method method = FixtureProbeService.class.getMethod("countNotes");

    TransactionAttribute attr =
        txAttributeSource.getTransactionAttribute(method, FixtureProbeService.class);

    TransactionAttribute resolvedAttr = Objects.requireNonNull(attr);
    assertThat(resolvedAttr.getQualifier()).isEqualTo("fixtureTransactionManager");
  }

  @Test
  @DisplayName("should reject overlapping transactional package ownership at startup")
  void shouldRejectOverlappingTransactionalPackageOwnership() {
    DesktopPersistenceSliceDescriptor editorSlice =
        new DesktopPersistenceSliceDescriptor(
            "editor",
            "editor",
            "editor",
            List.of(),
            List.of(),
            List.of("com.catnib.poc.editor"),
            "editor.db",
            List.of(),
            "flyway_editor",
            false,
            false);
    DesktopPersistenceSliceDescriptor nestedSlice =
        new DesktopPersistenceSliceDescriptor(
            "editor-extra",
            "editorExtra",
            "editor-extra",
            List.of(),
            List.of(),
            List.of("com.catnib.poc.editor.usecase"),
            "editor-extra.db",
            List.of(),
            "flyway_editor_extra",
            false,
            false);

    assertThatThrownBy(
            () ->
                DesktopTransactionAttributeSourceConfig.buildTxManagersByPackagePrefix(
                    List.of(editorSlice, nestedSlice)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Overlapping desktop transactional package ownership");
  }

  @Test
  @DisplayName("should fail closed for transactional classes outside owned package prefixes")
  void shouldFailClosedForUnmappedTransactionalClasses() throws NoSuchMethodException {
    TransactionAttributeSource attributeSource =
        new DesktopTransactionAttributeSourceConfig.PackageOwnedTransactionAttributeSource(
            java.util.Map.of("com.catnib.poc.editor", "editorTransactionManager"));

    Method method = UnmappedTransactionalService.class.getMethod("run");

    assertThatThrownBy(
            () ->
                attributeSource.getTransactionAttribute(method, UnmappedTransactionalService.class))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("fail-closed");
  }

  @Transactional
  static class UnmappedTransactionalService {
    public void run() {}
  }
}
